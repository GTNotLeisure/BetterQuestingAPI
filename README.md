# BetterQuestingAPI

[简体中文](README.zh-CN.md) | **English**

BetterQuestingAPI is a Minecraft 1.7.10 (Forge) library mod that lets other mods **add, import, and tweak BetterQuesting quests at runtime** — without polluting world save files or wiping player progress.

## Requirements

- **Minecraft**: 1.7.10 (Forge)
- **BetterQuesting**: `3.8.96-GTNH` or newer
- **GTNHLib** & **UniMixins** (GTNH runtime environment)
- **Side**: Required on the server, optional on the client (`acceptableRemoteVersions = "*"`)

## What It Does

- **Define quests in Java**: Clean fluent builders for chapters, quests, prerequisites, icons, tasks, and rewards.
- **Import BetterQuesting folders from mod assets**: Bundle exported BetterQuesting `DefaultQuests` folders inside `assets/<modid>/...` and load them all at once or pick specific chapters. If a modpack edits those imported quests locally, BetterQuestingAPI detects the local files and respects the modpack's overrides.
- **Patch quests from other mods**: Non-destructively modify registered quests (for example, adding an extra task or reward) without editing the original mod.
- **Keep saves clean & progress intact**: Code-registered chapters and quests are automatically filtered out when BetterQuesting writes world configs or `/bq_admin default save` snapshots, while player progress is preserved across reloads.
- **Automatic reload hooks**: Supports Java SPI (`QuestReloadService`) and `@QuestReloader` so mods can rebuild dynamic quests whenever BetterQuesting reloads.
- **Built-in `/bqapi` debug command**: Inspect registered chapters and quests, trace which mod and call stack registered or patched them, search by keyword, or trigger a reload in-game.

---

## Adding BetterQuestingAPI to Your Mod

Add JitPack to your `repositories.gradle`:

```groovy
repositories {
    maven { url = uri("https://jitpack.io") }
}
```

Add the dependency in `dependencies.gradle` (replace `<version>` with a release tag, e.g. `1.1.4`):

```groovy
dependencies {
    implementation("com.github.GTNotLeisure:BetterQuestingAPI:<version>:dev")
}
```

Declare the load-order dependency in your `@Mod` annotation:

```java
@Mod(
    modid = "yourmodid",
    dependencies = "required-after:bqapi"
)
```

> BetterQuestingAPI also declares the Forge `@API` container `bqapi|api` on `com.hfstudio.bqapi.api`.

---

## Quick Start

All main entry points live in [`BQApi`](src/main/java/com/hfstudio/bqapi/BQApi.java). Register your chapters and quests during your mod's initialization phase (`FMLInitializationEvent` or `FMLPostInitializationEvent`).

### 1. Create Chapters and Quests in Code

```java
import com.hfstudio.bqapi.BQApi;
import com.hfstudio.bqapi.api.builder.Chapters;
import com.hfstudio.bqapi.api.builder.Quests;
import com.hfstudio.bqapi.api.builder.RewardBuilders;
import com.hfstudio.bqapi.api.builder.TaskBuilders;
import com.hfstudio.bqapi.api.definition.ChapterDefinition;
import com.hfstudio.bqapi.api.definition.QuestDefinition;

public class ExampleQuests {

    public static void register() {
        QuestDefinition collectLogs = Quests.quest("yourmod.collect_logs")
            .icon("minecraft:log", 1, 0)
            .main(true)
            .task(TaskBuilders.retrieval("logs")
                .slot(0) // Pin the slot so player progress survives task reordering
                .item("minecraft:log", 16, 0)
                .consume(true)
                .build())
            .reward(RewardBuilders.item("iron")
                .item("minecraft:iron_ingot", 4, 0)
                .build())
            .build();

        QuestDefinition smeltIron = Quests.quest("yourmod.smelt_iron")
            .prerequisite(collectLogs)
            .task(TaskBuilders.checkbox("confirm").build())
            .build();

        ChapterDefinition chapter = Chapters.chapter("yourmod.getting_started")
            .icon("minecraft:book", 1, 0)
            .quest(collectLogs.at(0, 0))          // Default size: 24x24
            .quest(smeltIron.at(48, 0, 24, 24))   // Custom position & size
            .build();

        BQApi.register(chapter);
    }
}
```

**Good to know:**
- **Stable UUIDs**: String IDs are deterministically converted into UUIDs (`BQStableIdFactory`), so keep your chapter/quest IDs consistent across updates. You can also pass `.uuid(...)` explicitly.
- **Chapter ordering**: New chapters appear at the end by default. Use `.orderAfter("other_chapter_id")` or `.orderAfter(otherUuid)` on `ChapterBuilder` / `ImportedChapterBuilder` to insert right after a specific chapter.
- **Stable task/reward slots**: Call `.slot(n)` on tasks or rewards whose progress should stay intact even if you reorder them later. Unpinned entries are auto-assigned to remaining slots.
- **Localization keys**: Use `quest.getNameLangKey()` / `quest.getDescLangKey()` (or [`BQApiLangKeys`](src/main/java/com/hfstudio/bqapi/BQApiLangKeys.java)) to get the standard BetterQuesting `.lang` keys for your quests and chapters.

### 2. Built-in Task & Reward Builders

| Category | Builder | What it does |
| --- | --- | --- |
| Task | `TaskBuilders.checkbox(id)` | Simple click-to-complete checkbox |
| Task | `TaskBuilders.retrieval(id)` | Submit/detect items (`item`, `consume`, `autoConsume`, `ignoreNbt`, `partialMatch`, `groupDetect`) |
| Task | `TaskBuilders.optionalRetrieval(id)` | Optional item retrieval task with the same options |
| Task | `TaskBuilders.location(id)` | Visit coordinates/dimension (`x`, `y`, `z`, `dimension`, `range`, `labelKey`, `visible`, `hideInfo`, `invert`, `taxiCab`) |
| Task | `TaskBuilders.raw(id)` | Any BetterQuesting / addon task by `factoryId` + `configNbt` |
| Reward | `RewardBuilders.item(id)` | Grant one or more items (`item(...)`) |
| Reward | `RewardBuilders.raw(id)` | Any BetterQuesting / addon reward by `factoryId` + `configNbt` |

### 3. Import Exported BetterQuesting Folders

If you design quests in-game with BetterQuesting's editor, copy the exported `DefaultQuests` structure (`Quests/`, `QuestLines/`, optional `QuestLinesOrder.txt`) into `src/main/resources/assets/<modid>/<path>/` and register it with one line:

```java
// Loads everything under assets/yourmodid/bqapi/quests
BQApi.registerImportedFolder("yourmodid", "bqapi/quests");
```

To pick only specific chapters from the same folder (sharing a single resource scan):

```java
ImportedQuestFolder folder = ImportedQuestFolders.folder("yourmodid", "bqapi/quests").build();

BQApi.registerAll(ImportedChapterBuilder.buildAll(
    folder,
    Chapters.imported("yourmod.intro").lineDirectory("Intro").uuidFromResource(),
    Chapters.imported("yourmod.steam").lineDirectory("Steam").uuidFromResource()
        .orderAfter("yourmod.intro")
));
```

> **Modpack overrides**: Unlike code-defined quests, imported quests are allowed to be overridden by BetterQuesting's local `DefaultQuests` files. If a modpack edits an imported quest and saves it, BetterQuestingAPI automatically backs off and lets the local file win.

### 4. Query and Patch Existing Quests

Look up registered chapters or quests at any time:

```java
boolean exists = BQApi.hasQuest("othermod.some_quest");
Optional<QuestDefinition> quest = BQApi.getQuest("othermod.some_quest");
Optional<ChapterDefinition> chapter = BQApi.getChapter("othermod.some_chapter");
```

Patch a quest registered by another mod without modifying its original definition:

```java
// Register once during startup (e.g. FMLPostInitializationEvent)
BQApi.patchQuest("othermod.some_quest", def ->
    Quests.copyOf(def)
        .task(TaskBuilders.retrieval("extra_diamond")
            .item("minecraft:diamond", 1, 0)
            .build())
        .build()
);
```

- Multiple patches on the same quest run in registration order.
- A patch must keep the quest's original ID and UUID (using `Quests.copyOf(def)` handles this automatically).
- **Do not** call `BQApi.patchQuest(...)` inside a reload callback — patches persist across reloads and would stack every time.

### 5. Dynamic Reload Callbacks

If your quests depend on runtime config or other loaded mods, implement [`QuestReloadService`](src/main/java/com/hfstudio/bqapi/api/QuestReloadService.java) so BetterQuestingAPI re-runs your registration logic before every apply/reload:

```java
public class MyQuestReloadService implements QuestReloadService {

    @Override
    public void reloadQuest() {
        if (Loader.isModLoaded("somemod")) {
            BQApi.register(buildCompatChapter());
        }
    }
}
```

Register it via Java SPI by creating `src/main/resources/META-INF/services/com.hfstudio.bqapi.api.QuestReloadService` containing:

```text
your.mod.package.MyQuestReloadService
```

You can also register callbacks directly in code via `BQApi.registerReloaderService(service)` or with the `@QuestReloader` annotation (`BQApi.registerReloader(MyClass.class)` on a class with `public static void reloadQuest()`). Make sure reload callbacks are idempotent.

### 6. Triggering Reinjection Manually

BetterQuestingAPI automatically injects quests when a world loads and when `/bq_admin default load` runs. If your mod changes quest definitions while a server is already running, trigger a sync on the server thread:

```java
MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
if (server != null) {
    BQApi.reinject(server);
}
```

Only the quests and chapters managed by BetterQuestingAPI are synced to remote players; the singleplayer/LAN host shares the server database directly and receives no redundant packets.

---

## In-Game Debug Commands

Requires OP permission level 2. Supports tab completion.

| Command | Description |
| --- | --- |
| `/bqapi info` | Show summary counts of registered chapters, quests, and patched quests |
| `/bqapi list [page]` | List all registered chapters with quest count, source mod, and caller location |
| `/bqapi chapter <id\|uuid> [quests\|stack]` | Inspect a chapter, list its quests, or print its registration call stack |
| `/bqapi quest <id\|uuid> [prereqs\|patches\|stack]` | Inspect a quest, its prerequisites, applied patches, or registration call stack |
| `/bqapi source <id\|uuid>` | Show which mod, class, and line registered a quest or chapter |
| `/bqapi search <keyword>` | Search registered chapter and quest IDs by keyword |
| `/bqapi reload` | Run reload callbacks and reinject all managed quests immediately |

---

## Building from Source

```bash
# Linux / macOS
./gradlew clean build
./gradlew test

# Windows
gradlew.bat clean build
gradlew.bat test
```

## License

Licensed under the [GNU General Public License v3.0](LICENSE).
