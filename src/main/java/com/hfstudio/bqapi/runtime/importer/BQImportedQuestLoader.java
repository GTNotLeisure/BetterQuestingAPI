package com.hfstudio.bqapi.runtime.importer;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ResourceLocation;

import com.hfstudio.bqapi.api.builder.QuestBuilder;
import com.hfstudio.bqapi.api.builder.Quests;
import com.hfstudio.bqapi.api.definition.ChapterDefinition;
import com.hfstudio.bqapi.api.definition.QuestDefinition;
import com.hfstudio.bqapi.api.definition.QuestPlacementDefinition;
import com.hfstudio.bqapi.api.definition.RawRewardDefinition;
import com.hfstudio.bqapi.api.definition.RawTaskDefinition;
import com.hfstudio.bqapi.api.importer.ImportedQuestFolder;
import com.hfstudio.bqapi.runtime.BQImportedChapterSource;
import com.hfstudio.bqapi.runtime.BQStableIdFactory;

import betterquesting.api.questing.IQuest;
import betterquesting.api.utils.NBTConverter;
import betterquesting.api.utils.UuidConverter;
import betterquesting.questing.QuestLineEntry;

public class BQImportedQuestLoader {

    public List<ChapterDefinition> importFolder(ImportedQuestFolder folder) {
        Objects.requireNonNull(folder, "folder");
        try {
            BQClasspathQuestResources resources = createResources(folder);
            QuestIndex questFiles = indexQuestFiles(resources);
            Map<UUID, Integer> orderIndex = resources.readQuestLineOrder();
            List<ImportedLineData> lines = new ArrayList<>();
            Set<UUID> lineIds = new HashSet<>();
            Set<String> chapterIds = new HashSet<>();
            for (String lineDirectory : resources.listDirectories("QuestLines")) {
                ImportedLineData line = readLine(resources, folder, lineDirectory, questFiles);
                if (!lineIds.add(line.uuid) || !chapterIds.add(defaultChapterId(folder, lineDirectory))) {
                    throw new IllegalArgumentException("Duplicate chapter ID or UUID in " + lineDirectory);
                }
                lines.add(line);
            }

            lines.sort(Comparator.comparingInt(line -> orderIndex.getOrDefault(line.uuid, Integer.MAX_VALUE)));

            List<ChapterDefinition> chapters = new ArrayList<>(lines.size());
            UUID previous = null;
            for (ImportedLineData line : lines) {
                chapters
                    .add(toChapterDefinition(defaultChapterId(folder, line.lineDirectory), line, line.uuid, previous));
                previous = line.uuid;
            }
            return chapters;
        } catch (IOException e) {
            throw new IllegalArgumentException(
                "Failed to import BetterQuesting folder " + folder.getClasspathRoot(),
                e);
        }
    }

    public ChapterDefinition importLine(String chapterId, ImportedQuestFolder folder, String lineDirectory,
        UUID explicitUuid, boolean uuidFromResource, String explicitOrderAfterEncoded, NBTTagCompound explicitIconNbt) {
        return importLines(
            folder,
            List.of(
                new LineRequest(
                    chapterId,
                    lineDirectory,
                    explicitUuid,
                    uuidFromResource,
                    explicitOrderAfterEncoded,
                    explicitIconNbt))).get(0);
    }

    /**
     * Shares the resource index for one batch. Results follow request order.
     */
    public List<ChapterDefinition> importLines(ImportedQuestFolder folder, List<LineRequest> requests) {
        Objects.requireNonNull(folder, "folder");
        if (requests.isEmpty()) {
            return Collections.emptyList();
        }
        try {
            BQClasspathQuestResources resources = createResources(folder);
            QuestIndex questFiles = indexQuestFiles(resources);
            Map<String, UUID> previousLines = null;
            List<ChapterDefinition> result = new ArrayList<>(requests.size());
            Set<String> ids = new HashSet<>();
            Set<UUID> uuids = new HashSet<>();
            for (LineRequest request : requests) {
                ImportedLineData line = readLine(resources, folder, request.lineDirectory, questFiles);
                UUID uuid = request.uuid != null ? request.uuid
                    : request.uuidFromResource ? line.uuid : BQStableIdFactory.chapter(request.id);
                if (!ids.add(request.id) || !uuids.add(uuid)) {
                    throw new IllegalArgumentException("Duplicate chapter ID or UUID in " + request.lineDirectory);
                }
                String after = request.orderAfterEncoded;
                if (after == null) {
                    if (previousLines == null) {
                        previousLines = indexPreviousLines(resources);
                    }
                    UUID previous = previousLines.get(request.lineDirectory);
                    after = previous == null ? null : UuidConverter.encodeUuid(previous);
                }
                result.add(
                    toChapterDefinition(
                        request.id,
                        line,
                        uuid,
                        after,
                        request.iconNbt == null ? line.iconNbt : request.iconNbt));
            }
            return List.copyOf(result);
        } catch (IOException e) {
            throw new IllegalArgumentException(
                "Failed to import BetterQuesting lines from " + folder.getClasspathRoot(),
                e);
        }
    }

    public record LineRequest(String id, String lineDirectory, UUID uuid, boolean uuidFromResource,
        String orderAfterEncoded, NBTTagCompound iconNbt) {

        public LineRequest {
            Objects.requireNonNull(id, "id");
            lineDirectory = ImportedQuestFolder.normalizeRelativePath(lineDirectory);
            iconNbt = iconNbt == null ? null : (NBTTagCompound) iconNbt.copy();
        }

        @Override
        public NBTTagCompound iconNbt() {
            return iconNbt == null ? null : (NBTTagCompound) iconNbt.copy();
        }
    }

    private ChapterDefinition toChapterDefinition(String chapterId, ImportedLineData line, UUID chapterUuid,
        UUID previousUuid) {
        return toChapterDefinition(
            chapterId,
            line,
            chapterUuid,
            previousUuid == null ? null : UuidConverter.encodeUuid(previousUuid),
            line.iconNbt);
    }

    private ChapterDefinition toChapterDefinition(String chapterId, ImportedLineData line, UUID chapterUuid,
        String orderAfterEncoded, NBTTagCompound iconNbt) {
        return new ChapterDefinition(
            chapterId,
            chapterUuid,
            orderAfterEncoded,
            iconNbt,
            line.templateNbt,
            line.placements,
            line.extraQuests,
            new BQImportedChapterSource(line.folder, line.lineDirectory));
    }

    private ImportedLineData readLine(BQClasspathQuestResources resources, ImportedQuestFolder folder,
        String lineDirectory, QuestIndex questFiles) throws IOException {
        NBTTagCompound lineNbt = resources.readNbt("QuestLines/" + lineDirectory + "/QuestLine.json");

        UUID lineUuid = readId(lineNbt, NBTConverter.UuidValueType.QUEST_LINE, "lineID", lineDirectory);
        Map<UUID, QuestDefinition> questsByUuid = new LinkedHashMap<>();
        for (ImportedQuestFileRef file : questFiles.byDirectory.getOrDefault(lineDirectory, Collections.emptyList())) {
            questsByUuid.put(file.uuid, file.resolve(folder));
        }
        List<QuestPlacementDefinition> placements = new ArrayList<>();
        Set<UUID> placedQuestIds = new HashSet<>();
        NBTTagList questPlacements = lineNbt.getTagList("quests", 10);
        if (questPlacements.tagCount() == 0) {
            questPlacements = new NBTTagList();
            // Native exports store each placement alongside QuestLine.json.
            for (String file : resources.listFiles("QuestLines/" + lineDirectory, ".json")) {
                if (!file.equals("QuestLine.json")) {
                    questPlacements.appendTag(resources.readNbt("QuestLines/" + lineDirectory + "/" + file));
                }
            }
        }
        for (int i = 0; i < questPlacements.tagCount(); i++) {
            NBTTagCompound tag = questPlacements.getCompoundTagAt(i);
            UUID id = readId(tag, NBTConverter.UuidValueType.QUEST, "id", lineDirectory);
            if (!placedQuestIds.add(id)) {
                throw new IllegalArgumentException("Duplicate placement for quest " + id + " in " + lineDirectory);
            }
            QuestDefinition quest = resolvePlacedQuest(folder, questFiles, questsByUuid, id);
            QuestLineEntry entry = new QuestLineEntry(tag);
            placements.add(quest.at(entry.getPosX(), entry.getPosY(), entry.getSizeX(), entry.getSizeY()));
        }

        resolveReferencedQuests(folder, questFiles, questsByUuid);
        List<QuestDefinition> extraQuests = new ArrayList<>();
        for (Map.Entry<UUID, QuestDefinition> questEntry : questsByUuid.entrySet()) {
            if (!placedQuestIds.contains(questEntry.getKey())) {
                extraQuests.add(questEntry.getValue());
            }
        }

        return new ImportedLineData(
            folder,
            lineDirectory,
            lineUuid,
            lineNbt,
            readItemProperty(lineNbt.getCompoundTag("properties"), "icon"),
            Collections.unmodifiableList(placements),
            Collections.unmodifiableList(extraQuests));
    }

    private QuestDefinition readQuest(ImportedQuestFolder folder, String lineDirectory, String questFile,
        UUID questUuid, NBTTagCompound questNbt) {
        NBTTagCompound propertiesNbt = questNbt.getCompoundTag("properties");

        String questId = defaultQuestId(folder, lineDirectory, questUuid);
        QuestBuilder builder = Quests.quest(questId)
            .uuid(questUuid)
            .templateNbt(questNbt)
            .main(readBooleanProperty(propertiesNbt, "isMain", false));

        NBTTagCompound iconNbt = readItemProperty(propertiesNbt, "icon");
        if (iconNbt != null) {
            builder.iconNbt(iconNbt);
        }

        NBTTagList prerequisites = questNbt.getTagList("preRequisites", 10);
        for (int i = 0; i < prerequisites.tagCount(); i++) {
            NBTTagCompound prerequisiteNbt = prerequisites.getCompoundTagAt(i);
            UUID prerequisite = readId(prerequisiteNbt, NBTConverter.UuidValueType.QUEST, "questID", questFile);
            IQuest.RequirementType type = prerequisiteNbt.hasKey("type", 99)
                ? IQuest.RequirementType.from(prerequisiteNbt.getByte("type"))
                : IQuest.RequirementType.NORMAL;
            builder.prerequisite(prerequisite, type);
        }

        if (questNbt.hasKey("preRequisites", 11)) {
            int[] ids = questNbt.getIntArray("preRequisites");
            byte[] types = questNbt.getByteArray("preRequisiteTypes");
            for (int i = 0; i < ids.length; i++) {
                builder.prerequisite(
                    UuidConverter.convertLegacyId(ids[i]),
                    i < types.length ? IQuest.RequirementType.from(types[i]) : IQuest.RequirementType.NORMAL);
            }
        }

        NBTTagList tasks = questNbt.getTagList("tasks", 10);
        for (int i = 0; i < tasks.tagCount(); i++) {
            NBTTagCompound rawTaskNbt = tasks.getCompoundTagAt(i);
            builder.task(
                new RawTaskDefinition(
                    questId + "/task/" + i,
                    rawTaskNbt.hasKey("index", 99) ? rawTaskNbt.getInteger("index") : -1,
                    new ResourceLocation(rawTaskNbt.getString("taskID")),
                    stripKeys(rawTaskNbt, "taskID", "index")));
        }

        NBTTagList rewards = questNbt.getTagList("rewards", 10);
        for (int i = 0; i < rewards.tagCount(); i++) {
            NBTTagCompound rawRewardNbt = rewards.getCompoundTagAt(i);
            builder.reward(
                new RawRewardDefinition(
                    questId + "/reward/" + i,
                    rawRewardNbt.hasKey("index", 99) ? rawRewardNbt.getInteger("index") : -1,
                    new ResourceLocation(rawRewardNbt.getString("rewardID")),
                    stripKeys(rawRewardNbt, "rewardID", "index")));
        }

        return builder.build();
    }

    protected BQClasspathQuestResources createResources(ImportedQuestFolder folder) {
        return new BQClasspathQuestResources(folder);
    }

    private QuestDefinition resolvePlacedQuest(ImportedQuestFolder folder, QuestIndex questFiles,
        Map<UUID, QuestDefinition> quests, UUID questUuid) {
        QuestDefinition quest = quests.get(questUuid);
        if (quest != null) {
            return quest;
        }
        ImportedQuestFileRef source = questFiles.byId.get(questUuid);
        if (source == null) {
            throw new IllegalArgumentException(
                "Missing quest file for placement " + questUuid + " in " + folder.getClasspathRoot());
        }
        quest = source.resolve(folder);
        quests.put(questUuid, quest);
        return quest;
    }

    private boolean readBooleanProperty(NBTTagCompound propertiesNbt, String key, boolean defaultValue) {
        if (propertiesNbt == null) {
            return defaultValue;
        }
        NBTTagCompound domain = propertiesNbt.getCompoundTag("betterquesting");
        if (!domain.hasKey(key, 99)) {
            return defaultValue;
        }
        return domain.getBoolean(key);
    }

    private NBTTagCompound readItemProperty(NBTTagCompound propertiesNbt, String key) {
        if (propertiesNbt == null) {
            return null;
        }
        NBTTagCompound domain = propertiesNbt.getCompoundTag("betterquesting");
        if (!domain.hasKey(key, 10)) {
            return null;
        }
        return (NBTTagCompound) domain.getCompoundTag(key)
            .copy();
    }

    private QuestIndex indexQuestFiles(BQClasspathQuestResources resources) throws IOException {
        Map<UUID, ImportedQuestFileRef> byId = new HashMap<>();
        Map<String, List<ImportedQuestFileRef>> byDirectory = new HashMap<>();
        for (String questDirectory : resources.listDirectories("Quests")) {
            for (String questFile : resources.listFiles("Quests/" + questDirectory, ".json")) {
                NBTTagCompound questNbt = resources.readNbt("Quests/" + questDirectory + "/" + questFile);
                UUID questUuid = readId(questNbt, NBTConverter.UuidValueType.QUEST, "questID", questFile);
                ImportedQuestFileRef file = new ImportedQuestFileRef(questDirectory, questFile, questUuid, questNbt);
                ImportedQuestFileRef previous = byId.putIfAbsent(questUuid, file);
                byDirectory.computeIfAbsent(questDirectory, key -> new ArrayList<>())
                    .add(file);
                if (previous != null) {
                    throw new IllegalArgumentException(
                        "Duplicate quest UUID " + questUuid
                            + " in "
                            + previous.lineDirectory
                            + "/"
                            + previous.questFile
                            + " and "
                            + questDirectory
                            + "/"
                            + questFile);
                }
            }
        }
        return new QuestIndex(byId, byDirectory);
    }

    private void resolveReferencedQuests(ImportedQuestFolder folder, QuestIndex questFiles,
        Map<UUID, QuestDefinition> questsByUuid) {
        Deque<UUID> pending = new ArrayDeque<>();
        Set<UUID> visited = new HashSet<>();
        for (QuestDefinition quest : questsByUuid.values()) {
            pending.addAll(quest.getPrerequisites());
        }

        while (!pending.isEmpty()) {
            UUID prerequisiteUuid = pending.removeFirst();
            if (!visited.add(prerequisiteUuid) || questsByUuid.containsKey(prerequisiteUuid)) {
                continue;
            }

            ImportedQuestFileRef questRef = questFiles.byId.get(prerequisiteUuid);
            if (questRef == null) {
                continue;
            }

            QuestDefinition prerequisite = questRef.resolve(folder);
            questsByUuid.put(prerequisite.getUuid(), prerequisite);
            pending.addAll(prerequisite.getPrerequisites());
        }
    }

    private UUID readId(NBTTagCompound tag, NBTConverter.UuidValueType type, String legacyKey, String source) {
        return type.tryReadId(tag)
            .orElseGet(() -> {
                if (tag.hasKey(legacyKey, 99) && tag.getInteger(legacyKey) >= 0) {
                    return UuidConverter.convertLegacyId(tag.getInteger(legacyKey));
                }
                throw new IllegalArgumentException("Missing or invalid " + legacyKey + " in " + source);
            });
    }

    private Map<String, UUID> indexPreviousLines(BQClasspathQuestResources resources) throws IOException {
        Map<UUID, Integer> orderIndex = resources.readQuestLineOrder();
        List<ImportedLineRef> refs = new ArrayList<>();
        for (String dir : resources.listDirectories("QuestLines")) {
            NBTTagCompound lineNbt = resources.readNbt("QuestLines/" + dir + "/QuestLine.json");
            UUID lineUuid = readId(lineNbt, NBTConverter.UuidValueType.QUEST_LINE, "lineID", dir);
            refs.add(new ImportedLineRef(dir, lineUuid));
        }
        refs.sort(Comparator.comparingInt(ref -> orderIndex.getOrDefault(ref.uuid, Integer.MAX_VALUE)));
        Map<String, UUID> result = new HashMap<>();
        UUID previous = null;
        for (ImportedLineRef ref : refs) {
            result.put(ref.lineDirectory, previous);
            previous = ref.uuid;
        }
        return result;
    }

    private NBTTagCompound stripKeys(NBTTagCompound source, String... keys) {
        NBTTagCompound copy = (NBTTagCompound) source.copy();
        for (String key : keys) {
            copy.removeTag(key);
        }
        return copy;
    }

    private String defaultChapterId(ImportedQuestFolder folder, String lineDirectory) {
        return folder.getModId() + ":imported/" + sanitize(folder.getRootPath()) + "/" + sanitize(lineDirectory);
    }

    private String defaultQuestId(ImportedQuestFolder folder, String lineDirectory, UUID questUuid) {
        return defaultChapterId(folder, lineDirectory) + "/quest/"
            + UuidConverter.encodeUuidStripPadding(questUuid)
                .replace('=', '_');
    }

    private String sanitize(String value) {
        return value.replace('\\', '/')
            .replaceAll("[^a-zA-Z0-9/_\\-.]", "_");
    }

    private record ImportedLineData(ImportedQuestFolder folder, String lineDirectory, UUID uuid,
        NBTTagCompound templateNbt, NBTTagCompound iconNbt, List<QuestPlacementDefinition> placements,
        List<QuestDefinition> extraQuests) {}

    private record ImportedLineRef(String lineDirectory, UUID uuid) {}

    private record QuestIndex(Map<UUID, ImportedQuestFileRef> byId,
        Map<String, List<ImportedQuestFileRef>> byDirectory) {}

    private class ImportedQuestFileRef {

        private final String lineDirectory;
        private final String questFile;
        private final UUID uuid;
        private NBTTagCompound template;
        private QuestDefinition definition;

        private ImportedQuestFileRef(String lineDirectory, String questFile, UUID uuid, NBTTagCompound template) {
            this.lineDirectory = lineDirectory;
            this.questFile = questFile;
            this.uuid = uuid;
            this.template = template;
        }

        private QuestDefinition resolve(ImportedQuestFolder folder) {
            if (definition == null) {
                definition = readQuest(folder, lineDirectory, questFile, uuid, template);
                template = null;
            }
            return definition;
        }
    }
}
