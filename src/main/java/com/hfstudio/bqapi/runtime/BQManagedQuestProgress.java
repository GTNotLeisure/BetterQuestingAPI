package com.hfstudio.bqapi.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.hfstudio.bqapi.BQApi;

import betterquesting.api.utils.NBTConverter;
import betterquesting.api.utils.UuidConverter;
import betterquesting.questing.QuestDatabase;

public class BQManagedQuestProgress {

    private static final List<ProgressBatch> pendingBatches = new ArrayList<>();

    private BQManagedQuestProgress() {}

    public static synchronized void reset() {
        pendingBatches.clear();
    }

    public static synchronized void capture(NBTTagList progressList, boolean merge) {
        if (!merge) {
            pendingBatches.clear();
        }
        if (progressList == null || progressList.tagCount() <= 0) {
            return;
        }
        NBTTagList capturedProgress = new NBTTagList();
        int count = progressList.tagCount();
        for (int i = 0; i < count; i++) {
            NBTTagCompound questProgress = progressList.getCompoundTagAt(i);
            Optional<UUID> questUuid = readQuestUuid(questProgress);
            if (!questUuid.isPresent() || QuestDatabase.INSTANCE.containsKey(questUuid.get())) {
                continue;
            }
            capturedProgress.appendTag((NBTBase) questProgress.copy());
        }
        if (capturedProgress.tagCount() <= 0) {
            return;
        }
        pendingBatches.add(new ProgressBatch(capturedProgress, merge));
    }

    public static synchronized void replay() {
        replay(BQApi.getManagedQuestUuids());
    }

    public static synchronized void replay(Set<UUID> managedQuestUuids) {
        if (pendingBatches.isEmpty()) {
            return;
        }
        if (managedQuestUuids.isEmpty()) {
            pendingBatches.clear();
            return;
        }

        for (ProgressBatch batch : pendingBatches) {
            NBTTagList replayableProgress = new NBTTagList();
            int count = batch.progressList.tagCount();
            for (int i = 0; i < count; i++) {
                NBTTagCompound questProgress = batch.progressList.getCompoundTagAt(i);
                Optional<UUID> questUuid = readQuestUuid(questProgress);
                if (!questUuid.isPresent() || !managedQuestUuids.contains(questUuid.get())) {
                    continue;
                }
                replayableProgress.appendTag(questProgress);
            }

            if (replayableProgress.tagCount() <= 0) {
                continue;
            }

            // Reapply the in-memory snapshot without loading or marking dormant players for saving.
            QuestDatabase.INSTANCE.readLoadedProgressFromNBT(replayableProgress, batch.merge);
        }

        pendingBatches.clear();
    }

    private static Optional<UUID> readQuestUuid(NBTTagCompound questProgress) {
        Optional<UUID> questUuid = NBTConverter.UuidValueType.QUEST.tryReadId(questProgress);
        if (questUuid.isPresent()) {
            return questUuid;
        }
        if (questProgress.hasKey("questID", 99)) {
            return Optional.of(UuidConverter.convertLegacyId(questProgress.getInteger("questID")));
        }
        return Optional.empty();
    }

    private record ProgressBatch(NBTTagList progressList, boolean merge) {}
}
