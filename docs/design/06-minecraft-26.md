# MineBox3D 在 Minecraft 26.x 上

> 26.x 分支的布局，以及每个版本哪些地方按它自己的框架重新做了、为什么。00–05 写的是 1.21 上的设计，目标和原理照旧；和这里不一样的以这里为准。

## 1. 分支和文件夹

- 1.21 在 `main`，是 base：新功能先在那里做，再搬到这里。26.x 分支上每个版本一个文件夹，每个文件夹是一个**独立的 Gradle 工程**，自己开、自己跑，不靠根目录。

```text
common/            不认识 Minecraft 的部分：Box3D 的 Java 绑定、物理、它的 JUnit 和基准
native/            Box3D（子模块）和 JNI 桥
gradle/            native.gradle（编原生库）、mod.gradle（每个版本共用的构建）、dev-setup.gradle
build.gradle       只有 common/ + native/ 的工程：JUnit、bench、整个分支的格式化
26.1/ 26.2/ ...    一个版本的 mod：build.gradle、gradle.properties（版本号都在这）、src/
docs/              设计文档
```

- `common/` 和 `native/` 每个版本都一样，只放一份。每个版本把 `common/` 的源码**编进自己的 mod**，并用自己的依赖版本再跑一遍它的 JUnit，发布的 jar 和 1.21 一样是一个。
- `mc`、`mixin`、`client` 和它们的测试碰 Minecraft，每个版本一份，哪怕现在相同。版本之间不写「如果是 26.3」的开关。
- `mod_version` = `<Minecraft 版本>.<1.21 上对应的那一版>`，例如 `26.3.0.6` 对应 `21.1.0.6`。产物名 `minebox3d-26.3`。

### 1.1 从 1.21 搬一个功能过来

1. `physics`、`internal`、`natives` 包和 `native/` 的改动原样搬进 `common/` / `native/`，根目录 `./gradlew test`。
2. `mc` / `mixin` / `client` 的改动先搬到 `26.1/`，对着 §2 看这块逻辑在 26.x 上是不是已经换了做法，跑完整套测试，再依次到 26.2、26.3、26.4。
3. 每个版本的测试：`./gradlew test`、`runGameTestServer`、多进程联机（`gradle/ldlib2-mptest.gradle`）、画面（`gradle/ldlib2-uitest.gradle`）。

## 2. 哪些地方重新做了

### 2.1 26.1

| 1.21 的做法 | 26.1 | 为什么 |
|---|---|---|
| 载具移动包不带 `onGround`，服务端从脚下有没有刚体推出来（04 §29） | 删掉，直接用包里的 | 26.1 的载具移动包带 `onGround`，摔落也按包里的算。玩家自己那一遍（`move(SELF)`）的处理还在 |
| 底座带着实体走 = `setPos` | 同时记进 `Entity.addMovementThisTick` | 26.1 按「这一 tick 走过的每一段」触发方块效果。不记的话，平台带着人快速穿过蜘蛛网、传送门、绊线时什么都不会发生 |
| 三个轴自己排先后扫 | 用 `Direction.axisStepOrder` | 顺序由原版定，不再自己抄一份 |
| 移动包坐标存在 mixin 的字段里，读 x 时写、读 z 时清 | `@Share` 局部变量；载具用包的 `position()` | 位置在一次调用里，不跨调用 |
| 挡掉原版对「站在刚体上的实体」的移动包，挂在每个包的处理上 | 挂在 `Entity.moveOrInterpolateTo`，直接放置的两处另挂 | 26.1 的移动包都汇到这一个入口 |
| 客户端进配置阶段时物理要自己卸（`MinecraftMixin`） | 删掉 | 26.1 这时会发 `LevelEvent.Unload` |
| 调试视图自己画线 | 注册成原版的调试渲染器，用 `Gizmos` | 26.1 的渲染先提取状态再画，调试线有原版自己的通道 |
| `@GameTest` 注解的 GameTest | 测试登记进原版的 `test_instance` / `test_environment` 注册表 | 26.1 去掉了注解；`test/gametest/GameTest.java` 是我们自己的注解，只负责登记 |

### 2.2 26.2：弹性是一套规则

- 26.2 的方块和实体都有自己的弹性系数（`Block.getBounceRestitution`、`Entity.getEntityBounciness`），原版只有一条反弹规则。
- 地形：刚体在方块上的弹性 = 方块自己的 × 0.8（原版对非生物用的系数）。1.21 上只有史莱姆块是单独登记的，26.2 上床也弹。模组方块不用登记就对。
- 会弹的实体（装了方块的 sulfur cube）推刚体：以前撞上后和刚体同速，现在按 `u - e(v - u)` 弹回，刚体多得 `(1 + e)` 倍冲量。撞很重的刚体 = 撞墙。潜行（`isSuppressingBounce`）不弹。

### 2.3 26.3：移动是一段路

- 26.3 的移动包带的是**一段路**（`PositionPath`），客户端沿着它插值，本地玩家的视角也由原版插值。
  - 站在刚体上的实体：收包时记路的终点，离开刚体时从那里接着走。
  - 站在转台上镜头一 tick 一跳（04 §21.2）由原版解决，`EntityBases.turnsWithItsBase` 和对应的 mixin 删掉。
  - 两边都模拟的实体（掉落物、TNT、箭）按记下的移动插值，底座带着走的那段也要用 `recordMovement` 记，否则掉落物在移动平台上一顿一顿。联机场景 `PlayerOnBodyScenario` 有一个甲板上的掉落物专门看这个。
- 26.3 对传送的应答带坐标，并且和移动包走同一个处理。所以坐标换算挂在 `handleMovePlayer` 里的那次调用上，应答不换算：那本来就是服务端给的位置。
- 26.3 会给「站在空气上」的客户端补发脚下的方块。站在刚体上的不算站在空气上，不发，否则每 tick 都在发。
- 服务端给客户端的速度：`hurtMarked` 改名 `syncVelocity`。

### 2.4 26.4：摔落按走过的路算，实体在物理步之前就发出去

- **摔落**：26.4 之前只在实体自己 `move` 时累计。26.4 改成 tick 末把这一 tick 走过的每一段的下降加起来（`applyEffectsFromBlocks`），而底座带着走的也在里面（§2.1）。直接搬过来的后果：升降台一 tick 下降多少，站在上面的实体就「摔」多少；在快速下降的升降台上跳一下会摔伤。
  - 做法：底座带的每一段记在实体上（`EntityBases.Holder.minebox3d$carried`），累计摔落时跳过（`EntityBases.upWithout`）。方块效果照样看整段路。
  - 由客户端控制的（玩家、玩家骑的）按包里的位移算，和以前的版本一样，没有动。
- **刚体推玩家和玩家骑的**：物理步在 level tick 之后（`LevelTickEvent.Post`）。26.3 及以前，实体变化在下一个 level tick 一开头、实体 tick 之前发，推力赶得上；26.4 改到 level tick 末尾发，这时实体已经又 tick 过一遍，玩家划的船在服务端每 tick 把速度清零，推力整个丢掉。
  - 做法：和 26.4 的爆炸一样，直接把**这次的推力**发给控制它的客户端（`ClientboundAddEntityMotionPacket`），客户端加到自己的速度上；服务端不模拟的（`canSimulateMovement`）就不在服务端推。
  - 和以前的版本不同的一点：1.21 到 26.3 发给玩家的是服务端那份速度（`syncVelocity`），发之前先被服务端自己跑的那一遍衰减过一次；26.4 发的是推力本身，所以站在地上的玩家被推得比以前足。
- **落进水里**：26.4 只在实体自己 tick 时看它碰没碰到水，移动包里不看。一个包从水面上直接到水底的方块，在方块上和刚体上都会摔伤，这是原版的。
- 实体的朝向随位置包一起发（`handleEntityPositionSync` 里也有 `lerpHeadTo`），「站在刚体上的不听原版的」在两处都挂。

## 3. 各版本的依赖

| | NeoForge（开发用） | 最低 NeoForge | LDLib2（只给测试） |
|---|---|---|---|
| 26.1 | 26.1.2.130 | 26.1.2.100 | 26.1.2.51 |
| 26.2 | 26.2.0.95 | 26.2.0.67 | 26.2.2.52 |
| 26.3 | 26.3.0.119 | 26.3.0.16-beta | 26.3.2.52 |
| 26.4 | 26.4.0.34-beta | 26.4.0.25-beta | 26.4.2.52 |

都用 JDK 25。每个版本的 GameTest 在「最低 NeoForge」上也跑过（`-Pneo_version=<最低版本>`）。
