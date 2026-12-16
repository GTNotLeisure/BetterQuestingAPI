package com.hfstudio.bqapi.mixins.late.BetterQuesting;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.google.common.collect.ImmutableSet;
import com.hfstudio.bqapi.BQApi;
import com.hfstudio.bqapi.runtime.BQManagedQuestProgress;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;

import betterquesting.api.questing.IQuest;
import betterquesting.api.questing.IQuestLine;
import betterquesting.commands.admin.QuestCommandDefaults;
import betterquesting.network.handlers.NetChapterSync;
import betterquesting.network.handlers.NetSettingSync;
import betterquesting.questing.QuestDatabase;
import betterquesting.questing.QuestLineDatabase;
import cpw.mods.fml.common.FMLCommonHandler;

@Mixin(value = QuestCommandDefaults.class, remap = false)
public abstract class MixinQuestCommandDefaults {

    @Redirect(
        method = "save(Lnet/minecraft/command/ICommandSender;Ljava/lang/String;Ljava/io/File;)V",
        at = @At(
            value = "INVOKE",
            target = "Lbetterquesting/questing/QuestLineDatabase;getOrderedEntries()Ljava/util/List;"))
    private static List<Map.Entry<UUID, IQuestLine>> hfstudio$bqapi$filterQuestLinesForSave(
        QuestLineDatabase instance) {
        Set<UUID> filteredChapterUuids = BQApi.getSaveFilteredChapterUuids();
        if (filteredChapterUuids.isEmpty()) {
            return instance.getOrderedEntries();
        }
        return instance.getOrderedEntries()
            .stream()
            .filter(entry -> !filteredChapterUuids.contains(entry.getKey()))
            .collect(Collectors.toCollection(ArrayList::new));
    }

    @Redirect(
        method = "save(Lnet/minecraft/command/ICommandSender;Ljava/lang/String;Ljava/io/File;)V",
        at = @At(value = "INVOKE", target = "Lbetterquesting/questing/QuestDatabase;entrySet()Ljava/util/Set;"))
    private static Set<Map.Entry<UUID, IQuest>> hfstudio$bqapi$filterQuestsForSave(QuestDatabase instance) {
        Set<UUID> filteredQuestUuids = BQApi.getSaveFilteredQuestUuids();
        if (filteredQuestUuids.isEmpty()) {
            return instance.entrySet();
        }
        return instance.entrySet()
            .stream()
            .filter(entry -> !filteredQuestUuids.contains(entry.getKey()))
            .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    @Redirect(
        method = "snapshot",
        at = @At(
            value = "INVOKE",
            target = "Lbetterquesting/questing/QuestDatabase;writeToNBT(Lnet/minecraft/nbt/NBTTagList;Ljava/util/List;)Lnet/minecraft/nbt/NBTTagList;"))
    private static NBTTagList hfstudio$bqapi$filterArchiveQuests(QuestDatabase instance, NBTTagList nbt,
        List<UUID> subset) {
        return instance.writeToNBT(nbt, filteredSubset(subset, BQApi.getSaveFilteredQuestUuids(), instance.keySet()));
    }

    @Redirect(
        method = "snapshot",
        at = @At(
            value = "INVOKE",
            target = "Lbetterquesting/questing/QuestLineDatabase;writeToNBT(Lnet/minecraft/nbt/NBTTagList;Ljava/util/List;)Lnet/minecraft/nbt/NBTTagList;"))
    private static NBTTagList hfstudio$bqapi$filterArchiveChapters(QuestLineDatabase instance, NBTTagList nbt,
        List<UUID> subset) {
        return instance.writeToNBT(nbt, filteredSubset(subset, BQApi.getSaveFilteredChapterUuids(), instance.keySet()));
    }

    @ModifyExpressionValue(
        method = "applyDatabase",
        at = @At(
            value = "INVOKE",
            target = "Lbetterquesting/questing/QuestDatabase;writeLoadedProgressToNBT(Lnet/minecraft/nbt/NBTTagList;Ljava/util/List;)Lnet/minecraft/nbt/NBTTagList;"),
        require = 1)
    private static NBTTagList hfstudio$bqapi$rememberProgress(NBTTagList progress,
        @Share("loadedProgress") LocalRef<NBTTagList> loadedProgress) {
        // Keep the snapshot local to this reload until BetterQuesting commits the staged database.
        loadedProgress.set(progress);
        return progress;
    }

    @Inject(
        method = "applyDatabase",
        at = @At(value = "INVOKE", target = "Lbetterquesting/handlers/SaveLoadHandler;ensureGlobalProgressLoaded()Z"),
        require = 1)
    private static void hfstudio$bqapi$restoreManagedQuests(CallbackInfoReturnable<Boolean> cir,
        @Share("loadedProgress") LocalRef<NBTTagList> loadedProgress) {
        BQManagedQuestProgress.capture(loadedProgress.get(), false);
        BQApi.getRuntime()
            .afterDatabaseLoad(hfstudio$bqapi$server());
    }

    @Redirect(
        method = "applyDatabase",
        at = @At(
            value = "INVOKE",
            target = "Lbetterquesting/network/handlers/NetSettingSync;sendSync(Lnet/minecraft/entity/player/EntityPlayerMP;)V"))
    private static void hfstudio$bqapi$syncSettingsToCurrentPlayers(EntityPlayerMP player) {
        if (player != null) {
            NetSettingSync.sendSync(player);
        } else {
            BQApi.getRuntime()
                .getSynchronizer()
                .syncSettings(hfstudio$bqapi$server());
        }
    }

    @Redirect(
        method = "applyDatabase",
        at = @At(
            value = "INVOKE",
            target = "Lbetterquesting/network/handlers/NetQuestSync;quickSync(Ljava/util/UUID;ZZ)V"))
    private static void hfstudio$bqapi$syncQuestsToCurrentPlayers(UUID questUuid, boolean config, boolean progress) {
        BQApi.getRuntime()
            .getSynchronizer()
            .syncQuests(hfstudio$bqapi$server(), questUuid, config, progress);
    }

    @Redirect(
        method = "applyDatabase",
        at = @At(
            value = "INVOKE",
            target = "Lbetterquesting/network/handlers/NetChapterSync;sendSync(Lnet/minecraft/entity/player/EntityPlayerMP;Ljava/util/Collection;)V"))
    private static void hfstudio$bqapi$syncChaptersToCurrentPlayers(EntityPlayerMP player, Collection<UUID> chapters) {
        if (player != null) {
            NetChapterSync.sendSync(player, chapters);
        } else {
            BQApi.getRuntime()
                .getSynchronizer()
                .syncChapters(hfstudio$bqapi$server(), chapters);
        }
    }

    @Unique
    private static MinecraftServer hfstudio$bqapi$server() {
        return FMLCommonHandler.instance()
            .getMinecraftServerInstance();
    }

    @Unique
    private static List<UUID> filteredSubset(List<UUID> subset, Set<UUID> managedUuids, Set<UUID> allAvailable) {
        if (managedUuids.isEmpty()) {
            return subset;
        }
        ImmutableSet.Builder<UUID> result = ImmutableSet.builder();
        for (UUID uuid : subset == null ? allAvailable : subset) {
            if (!managedUuids.contains(uuid)) {
                result.add(uuid);
            }
        }
        return result.build()
            .asList();
    }
}
