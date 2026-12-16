# BetterQuestingAPI

**简体中文** | [English](README.md)

BetterQuestingAPI 是一个面向 Minecraft 1.7.10（Forge）的前置库模组，让其他模组可以**用代码或资源包动态注册、导入、魔改 BetterQuesting 任务**——既不污染存档文件，也不会把玩家的任务进度弄丢。

## 运行环境

- **Minecraft**：1.7.10（Forge）
- **BetterQuesting**：`3.8.96-GTNH` 及以上
- **GTNHLib** 与 **UniMixins**（GTNH 运行环境）
- **安装端**：服务端必装，客户端可选（`acceptableRemoteVersions = "*"`）

## 核心功能

- **纯代码写任务**：提供链式 Builder，直接在 Java 里定义章节、任务、前置关系、图标、条件和奖励。
- **直接导入 BetterQuesting 导出的任务目录**：把 BetterQuesting 导出的 `DefaultQuests` 文件夹放进模组的 `assets/<modid>/...` 下即可一键导入，也支持按章节挑选导入。如果整合包作者在本地修改并保存了这些导入任务，BetterQuestingAPI 会自动识别并优先采用本地修改，不会强行覆盖回去。
- **给别的模组打任务补丁（Patch）**：不用改原模组，就能给已注册的任务追加条件、奖励或修改属性。
- **不污染存档，不丢进度**：代码注册的章节和任务在世界保存以及 `/bq_admin default save` 时会自动过滤，不写死进存档；重载时自动迁移并保留玩家进度。
- **支持动态重载回调**：支持 Java SPI（`QuestReloadService`）和 `@QuestReloader`，在世界加载、`/bq_admin default load` 或 `/bqapi reload` 时自动重新构建任务。
- **内置 `/bqapi` 调试指令**：游戏内直接查已注册的章节/任务、定位是哪个模组哪一行代码注册或 Patch 的、按关键词搜索，以及一键热重载。

---

## 在你的模组中引入依赖

在 `repositories.gradle` 中添加 JitPack 仓库：

```groovy
repositories {
    maven { url = uri("https://jitpack.io") }
}
```

在 `dependencies.gradle` 中添加依赖（将 `<version>` 替换为发布标签，例如 `1.1.4`）：

```groovy
dependencies {
    implementation("com.github.GTNotLeisure:BetterQuestingAPI:<version>:dev")
}
```

在你的模组主类 `@Mod` 中声明加载顺序依赖：

```java
@Mod(
    modid = "yourmodid",
    dependencies = "required-after:bqapi"
)
```

> 本模组同时在 `com.hfstudio.bqapi.api` 包声明了 Forge `@API` 容器 `bqapi|api`。

---

## 快速上手

所有主要入口都在 [`BQApi`](src/main/java/com/hfstudio/bqapi/BQApi.java)。建议在模组初始化阶段（`FMLInitializationEvent` 或 `FMLPostInitializationEvent`）完成注册。

### 1. 用代码注册章节和任务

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
                .slot(0) // 固定槽位号，之后调整任务顺序也不会丢玩家进度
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
            .quest(collectLogs.at(0, 0))          // 默认尺寸 24x24
            .quest(smeltIron.at(48, 0, 24, 24))   // 自定义坐标与尺寸
            .build();

        BQApi.register(chapter);
    }
}
```

**实用细节：**
- **稳定的 UUID**：字符串 ID 会通过 `BQStableIdFactory` 确定性地生成 UUID，更新模组时请保持 ID 不变；也可以用 `.uuid(...)` 手动指定 UUID。
- **控制章节顺序**：新章节默认排在最后。在 `ChapterBuilder` 或 `ImportedChapterBuilder` 上调用 `.orderAfter("目标章节ID")` 或 `.orderAfter(目标UUID)`，即可插到指定章节后面。
- **固定槽位保进度**：给需要长期保留进度的任务或奖励加上 `.slot(n)`，即使后续增删或调整列表顺序，进度也不会错位。未指定的条目会自动分配剩余槽位。
- **本地化键**：调用 `quest.getNameLangKey()` / `quest.getDescLangKey()`（或使用 [`BQApiLangKeys`](src/main/java/com/hfstudio/bqapi/BQApiLangKeys.java)）可直接拿到 BetterQuesting 标准的 `.lang` 翻译键。

### 2. 内置的任务条件与奖励 Builder

| 类别 | Builder | 用途 |
| --- | --- | --- |
| 条件（Task） | `TaskBuilders.checkbox(id)` | 点击即完成的勾选任务 |
| 条件（Task） | `TaskBuilders.retrieval(id)` | 物品检测/提交（支持 `item`、`consume`、`autoConsume`、`ignoreNbt`、`partialMatch`、`groupDetect`） |
| 条件（Task） | `TaskBuilders.optionalRetrieval(id)` | 可选物品检测/提交，配置项同上 |
| 条件（Task） | `TaskBuilders.location(id)` | 到达指定维度/坐标（支持 `x`、`y`、`z`、`dimension`、`range`、`labelKey`、`visible`、`hideInfo`、`invert`、`taxiCab`） |
| 条件（Task） | `TaskBuilders.raw(id)` | 通用原始定义，用 `factoryId` + `configNbt` 接入任意 BetterQuesting 扩展任务 |
| 奖励（Reward） | `RewardBuilders.item(id)` | 发放一个或多个物品（`item(...)`） |
| 奖励（Reward） | `RewardBuilders.raw(id)` | 通用原始定义，用 `factoryId` + `configNbt` 接入任意 BetterQuesting 扩展奖励 |

### 3. 从模组资源目录导入任务

如果你习惯先在游戏里用 BetterQuesting 编辑器排好任务，把导出的 `DefaultQuests` 目录结构（含 `Quests/`、`QuestLines/`，可选 `QuestLinesOrder.txt`）放进 `src/main/resources/assets/<modid>/<路径>/`，一行代码就能全部导入：

```java
// 自动导入 assets/yourmodid/bqapi/quests 下的所有章节
BQApi.registerImportedFolder("yourmodid", "bqapi/quests");
```

如果只想挑选其中几个章节（共用一次资源扫描）：

```java
ImportedQuestFolder folder = ImportedQuestFolders.folder("yourmodid", "bqapi/quests").build();

BQApi.registerAll(ImportedChapterBuilder.buildAll(
    folder,
    Chapters.imported("yourmod.intro").lineDirectory("Intro").uuidFromResource(),
    Chapters.imported("yourmod.steam").lineDirectory("Steam").uuidFromResource()
        .orderAfter("yourmod.intro")
));
```

> **整合包本地覆盖机制**：与纯代码注册的任务不同，资源导入的任务允许整合包通过 BetterQuesting 本地的 `DefaultQuests` 文件进行魔改。一旦检测到本地文件存在同 UUID 的修改，BetterQuestingAPI 会自动让步，以整合包的本地文件为准。

### 4. 查询与 Patch 已有任务

随时按 ID 或 UUID 查询已注册的章节与任务：

```java
boolean exists = BQApi.hasQuest("othermod.some_quest");
Optional<QuestDefinition> quest = BQApi.getQuest("othermod.some_quest");
Optional<ChapterDefinition> chapter = BQApi.getChapter("othermod.some_chapter");
```

给其他模组注册的任务打补丁，不会篡改原始定义，每次重载时按注册顺序自动叠加：

```java
// 在启动阶段（如 FMLPostInitializationEvent）注册一次即可
BQApi.patchQuest("othermod.some_quest", def ->
    Quests.copyOf(def)
        .task(TaskBuilders.retrieval("extra_diamond")
            .item("minecraft:diamond", 1, 0)
            .build())
        .build()
);
```

- 补丁必须保留原任务的 ID 和 UUID（使用 `Quests.copyOf(def)` 会自动保留）。
- **不要**在重载回调里调用 `BQApi.patchQuest(...)`，因为补丁是持久保存的，重复调用会导致每次重载都多叠一层。

### 5. 动态重载回调

如果你的任务需要根据联动模组或配置动态生成，可以实现 [`QuestReloadService`](src/main/java/com/hfstudio/bqapi/api/QuestReloadService.java)，每次重载前都会自动执行：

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

然后新建 Java SPI 声明文件 `src/main/resources/META-INF/services/com.hfstudio.bqapi.api.QuestReloadService`，写入实现类全限定名：

```text
your.mod.package.MyQuestReloadService
```

如果不想用 SPI，也可以直接调用 `BQApi.registerReloaderService(service)`，或者使用兼容注解 `@QuestReloader`（在声明了 `public static void reloadQuest()` 的类上调用 `BQApi.registerReloader(MyClass.class)`）。注意重载回调应保持幂等。

### 6. 运行时手动触发重注入

世界加载以及执行 `/bq_admin default load` 时，BetterQuestingAPI 会自动完成注入。如果你的模组在开服后动态改了任务，可以在服务端线程手动触发：

```java
MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
if (server != null) {
    BQApi.reinject(server);
}
```

重注入只会向在线的远程玩家增量同步受管的任务与章节，单人/局域网房主共享服务端任务库，不会收到多余的数据包。

---

## 游戏内调试指令

需要 OP 权限（等级 2），支持 Tab 补全。

| 指令 | 说明 |
| --- | --- |
| `/bqapi info` | 查看已注册章节数、任务数以及带 Patch 的任务数 |
| `/bqapi list [页码]` | 分页列出所有已注册章节，显示任务数、来源模组和注册位置 |
| `/bqapi chapter <ID\|UUID> [quests\|stack]` | 查看章节详情、列出章节内任务，或打印注册调用栈 |
| `/bqapi quest <ID\|UUID> [prereqs\|patches\|stack]` | 查看任务详情、前置任务、已应用的 Patch 列表或注册调用栈 |
| `/bqapi source <ID\|UUID>` | 快速定位某个任务或章节是由哪个模组、哪个类、哪一行注册的 |
| `/bqapi search <关键词>` | 按关键词模糊搜索已注册的章节与任务 ID |
| `/bqapi reload` | 立即执行重载回调并重新注入所有受管任务 |

---

## 从源码构建

```bash
# Linux / macOS
./gradlew clean build
./gradlew test

# Windows
gradlew.bat clean build
gradlew.bat test
```

## 开源协议

本项目基于 [GNU General Public License v3.0](LICENSE) 开源。
