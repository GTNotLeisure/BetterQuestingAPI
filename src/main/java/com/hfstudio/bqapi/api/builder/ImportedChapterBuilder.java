package com.hfstudio.bqapi.api.builder;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import com.hfstudio.bqapi.api.definition.ChapterDefinition;
import com.hfstudio.bqapi.api.importer.ImportedQuestFolder;
import com.hfstudio.bqapi.api.importer.ImportedQuestFolders;
import com.hfstudio.bqapi.runtime.BQStableIdFactory;
import com.hfstudio.bqapi.runtime.importer.BQImportedQuestLoader;
import com.hfstudio.bqapi.runtime.importer.BQImportedQuestLoader.LineRequest;

import betterquesting.api.utils.BigItemStack;
import betterquesting.api.utils.UuidConverter;

public class ImportedChapterBuilder {

    private final String id;
    private ImportedQuestFolder folder;
    private String lineDirectory;
    private UUID uuid;
    private boolean uuidFromResource;
    private String orderAfterEncoded;
    private NBTTagCompound iconNbt;

    public ImportedChapterBuilder(String id) {
        this.id = Objects.requireNonNull(id, "id");
    }

    public ImportedChapterBuilder resourceFolder(ImportedQuestFolder folder) {
        this.folder = Objects.requireNonNull(folder, "folder");
        return this;
    }

    public ImportedChapterBuilder resourceFolder(String modId, String rootPath) {
        return resourceFolder(
            ImportedQuestFolders.folder(modId, rootPath)
                .build());
    }

    public ImportedChapterBuilder lineDirectory(String lineDirectory) {
        this.lineDirectory = Objects.requireNonNull(lineDirectory, "lineDirectory");
        return this;
    }

    public ImportedChapterBuilder uuid(UUID uuid) {
        this.uuid = Objects.requireNonNull(uuid, "uuid");
        return this;
    }

    public ImportedChapterBuilder uuidFromResource() {
        this.uuidFromResource = true;
        return this;
    }

    public ImportedChapterBuilder orderAfterEncoded(String orderAfterEncoded) {
        this.orderAfterEncoded = orderAfterEncoded;
        return this;
    }

    /**
     * Places this chapter after the given UUID. Passing {@code null} clears the ordering constraint.
     */
    public ImportedChapterBuilder orderAfter(UUID afterUuid) {
        this.orderAfterEncoded = afterUuid == null ? null : UuidConverter.encodeUuid(afterUuid);
        return this;
    }

    /**
     * Resolves the target with {@link BQStableIdFactory#chapter(String)}; {@code null} clears the constraint.
     * Use the UUID overload for chapters registered with a custom UUID.
     */
    public ImportedChapterBuilder orderAfter(String afterId) {
        return orderAfter(afterId == null ? null : BQStableIdFactory.chapter(afterId));
    }

    public ImportedChapterBuilder icon(ItemStack icon) {
        this.iconNbt = Objects.requireNonNull(icon, "icon")
            .writeToNBT(new NBTTagCompound());
        return this;
    }

    public ImportedChapterBuilder icon(String itemId, int count, int damage) {
        this.iconNbt = SerializedItemNbt.of(Objects.requireNonNull(itemId, "itemId"), count, damage);
        return this;
    }

    public ImportedChapterBuilder icon(BigItemStack icon) {
        this.iconNbt = Objects.requireNonNull(icon, "icon")
            .writeToNBT(new NBTTagCompound());
        return this;
    }

    /**
     * Imports multiple chapters from one folder with a shared index. Builders can omit resourceFolder.
     */
    public static List<ChapterDefinition> buildAll(ImportedQuestFolder folder, ImportedChapterBuilder... chapters) {
        Objects.requireNonNull(folder, "folder");
        List<LineRequest> requests = new ArrayList<>(chapters.length);
        for (ImportedChapterBuilder chapter : chapters) {
            if (chapter.folder != null
                && (chapter.folder.getClassLoader() != folder.getClassLoader() || !chapter.folder.getClasspathRoot()
                    .equals(folder.getClasspathRoot()))) {
                throw new IllegalArgumentException("Mismatched resource folder for " + chapter.id);
            }
            requests.add(
                new LineRequest(
                    chapter.id,
                    chapter.lineDirectory,
                    chapter.uuid,
                    chapter.uuidFromResource,
                    chapter.orderAfterEncoded,
                    chapter.iconNbt));
        }
        return new BQImportedQuestLoader().importLines(folder, requests);
    }

    public ChapterDefinition build() {
        if (folder == null) {
            throw new IllegalStateException("resource folder must be provided");
        }
        if (lineDirectory == null || lineDirectory.isEmpty()) {
            throw new IllegalStateException("line directory must be provided");
        }
        return new BQImportedQuestLoader()
            .importLine(id, folder, lineDirectory, uuid, uuidFromResource, orderAfterEncoded, iconNbt);
    }
}
