<h1 align="center">MineBox3D</h1>

<p align="center">
  <b>Rigid-body physics for Minecraft.</b><br>
  <a href="https://github.com/erincatto/box3d">Box3D</a> bound to Java, with the world's blocks and entities streamed into the simulation.
</p>

<p align="center">
  <a href="https://github.com/Low-Drag-MC/MineBox3D/actions/workflows/build.yml?query=branch%3A26.x"><img src="https://github.com/Low-Drag-MC/MineBox3D/actions/workflows/build.yml/badge.svg?branch=26.x" alt="Build"></a>
  <img src="https://img.shields.io/badge/Minecraft-26.1%20%7C%2026.2%20%7C%2026.3%20%7C%2026.4-62b47a" alt="Minecraft 26.1, 26.2, 26.3 and 26.4">
  <img src="https://img.shields.io/badge/NeoForge-26.x-e68c37" alt="NeoForge 26.x">
  <img src="https://img.shields.io/badge/license-MIT-blue" alt="MIT License">
  <a href="https://low-drag-mc.github.io/LowDragMC-Doc/en/minebox3d/"><img src="https://img.shields.io/badge/docs-wiki-7a5cd6" alt="Wiki"></a>
  <a href="#built-with-claude"><img src="https://img.shields.io/badge/built%20with-Claude-d97757" alt="Built with Claude"></a>
</p>

<p align="center">
  <img src="docs/media/hero.webp" width="720" alt="Boxes, balls and capsules raining onto stairs, slabs, fences and walls">
</p>

MineBox3D is a library mod for NeoForge. Other mods use it to make bodies that fall, roll, stack, hinge and collide with the world the player sees. It adds no blocks or items of its own, and how a body looks is up to the mod that makes it.

This branch is for Minecraft 26.1 to 26.4, each in a folder of its own. Minecraft 1.21.1 is on [`main`](https://github.com/Low-Drag-MC/MineBox3D/tree/main), where new features are made first.

## Features

<table>
  <tr>
    <td width="50%"><img src="docs/media/terrain.webp" alt="Crates and balls on stone, ice and slime lanes"></td>
    <td width="50%"><img src="docs/media/edits.webp" alt="A pile of crates falling as the floor under it is removed"></td>
  </tr>
  <tr>
    <td><b>Block-exact terrain.</b> Every block's real collision boxes, through a voxel shape added to Box3D: stairs, slabs, fences and walls as Minecraft has them, no seams between blocks, ice that slides and slime that bounces.</td>
    <td><b>A changing world.</b> A block edit reaches the simulation at once, in about a microsecond. Terrain is streamed in only around moving bodies, and a body whose chunk unloads is parked until the chunk returns.</td>
  </tr>
  <tr>
    <td><img src="docs/media/entities.webp" alt="A minecart ploughing through stacks of crates"></td>
    <td><img src="docs/media/joints.webp" alt="A wrecking ball on a chain swinging through a wall of crates"></td>
  </tr>
  <tr>
    <td><b>Entities take part.</b> Entities near bodies become kinematic bodies that push them; bodies push entities back by mass; entities stand on, ride and step onto bodies.</td>
    <td><b>All of Box3D.</b> Spheres, capsules, boxes, hulls, meshes and height fields; revolute, spherical, prismatic, weld, wheel, distance, motor and configurable constraint joints; ray, shape and overlap queries; contact, sensor and joint events.</td>
  </tr>
</table>

- **Server-authoritative sync.** Mark a body synced and the clients near it receive it, interpolated between ticks, with optional client prediction and rewind.
- **Minecraft coordinates.** Positions are double precision, exact to the world border.
- **Safe from Java.** Arguments are checked before they reach native code, Box3D's failed checks become exceptions, and one world belongs to one thread at a time.
- **One jar, every desktop.** Windows x64, Linux x64 and arm64, macOS on Apple silicon and Intel.

## Performance

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/bench/tick-time-dark.svg">
    <img src="docs/bench/tick-time-light.svg" width="720" alt="Time per Minecraft tick against the number of dynamic bodies">
  </picture>
</p>

| Workload | Cost |
|---|---|
| 2,000 bodies tumbling onto terrain | **6.0 ms** a tick on one thread, 12% of the tick |
| One block edit | **0.8 µs**, about 750× faster than rebuilding its section as a mesh |
| A closest-hit ray cast | **0.83 µs** |

<p align="center">
  <img src="docs/media/scale.webp" width="420" alt="2,000 bodies poured into an arena, with the server's physics time on screen">
</p>

Every level tick runs 3 steps of 1/60 s with 4 substeps, on an AMD Ryzen 9 9900X. The full tables, the method and how to run it are in [docs/bench/results.md](docs/bench/results.md) and on the [wiki's performance page](https://low-drag-mc.github.io/LowDragMC-Doc/en/minebox3d/performance.html). Run it yourself with `./gradlew bench`.

## Use it

```groovy
repositories {
    maven { url = 'https://maven.firstdark.dev/snapshots' }
}

dependencies {
    implementation "com.lowdragmc.minebox3d:minebox3d-26.1:26.1.0.6" // or minebox3d-26.2:26.2.0.6, ...
}
```

```java
LevelPhysics physics = LevelPhysics.of(serverLevel); // null where the native library cannot load
if (physics != null) {
    Body crate = physics.createBody(new BodyDef().type(BodyType.DYNAMIC).position(x, y, z));
    crate.createShape(new ShapeDef().density(400), Geometry.Box.of(0.4f, 0.4f, 0.4f));
    LevelBodies.setSynced(crate, true); // simulated here, shown on the clients nearby
}
```

The [wiki](https://low-drag-mc.github.io/LowDragMC-Doc/en/minebox3d/) covers getting started, drawing bodies on the client, the physics API, terrain, entities, sync and debugging. In game, `/minebox3d spawn box 20` and `/minebox3d debug` try it out on the client.

## Build from source

You need JDK 25, CMake 3.22 or later, and a C compiler: Visual Studio 2022 on Windows, GCC or Clang elsewhere.

```text
git clone --recurse-submodules -b 26.x https://github.com/Low-Drag-MC/MineBox3D.git
cd MineBox3D
./gradlew mb3Setup          # once: the pre-commit format check
./gradlew build             # what the versions share: native library, JUnit, format check of the whole branch
cd 26.1                     # a version's folder is a Gradle build of its own
./gradlew build             # native library, jar, JUnit
./gradlew runGameTestServer # GameTests in a real server
```

| Folder | |
|---|---|
| `26.1/` `26.2/` `26.3/` `26.4/` | the mod for that Minecraft version, and its tests |
| `common/` | the Java binding of Box3D, which knows nothing of Minecraft, compiled into each version's jar |
| `native/` | Box3D and the JNI bridge |

What each version does its own way, and how to bring a feature over from `main`, is in [docs/design/06-minecraft-26.md](docs/design/06-minecraft-26.md).

`native/box3d` is MineBox3D's fork of Box3D (`Low-Drag-MC/box3d`, branch `minebox3d`), which adds the voxel terrain shape. What it changes and why is in [docs/design/02-box3d-fork.md](docs/design/02-box3d-fork.md). CI builds the native library for every platform and publishes the jars from [.github/workflows/build.yml](.github/workflows/build.yml).

## Built with Claude

MineBox3D is developed with [Claude](https://www.anthropic.com/claude), Anthropic's AI model, working in [Claude Code](https://claude.com/claude-code). Claude takes part in the code, the tests, the CI, the benchmarks and the documentation, including this README and the [wiki](https://low-drag-mc.github.io/LowDragMC-Doc/en/minebox3d/) with its recordings. The maintainer directs the work and decides what goes in.

## License

MineBox3D is released under the [MIT License](LICENSE).

The native library is built from [Box3D](https://github.com/erincatto/box3d) by Erin Catto, MIT licensed, together with the MIT-licensed code Box3D bundles (rapidhash, Verstable, qsort.h). Their copyright and permission notices are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md), and ship inside the jar as `THIRD_PARTY_NOTICES_minebox3d.md`.
