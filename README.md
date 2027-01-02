<div align="center">

<img src="src/main/resources/assets/cromlech/icon.png" alt="Three standing stones in a green outline" width="128">

# Cromlech

**English** · [Français](README.fr.md)

**Move a building. See it first. Change your mind.**

Outline what you built, push it where you want, compare before and after, then apply it or undo it.<br>
Until you apply, only you see it. Nothing to install for the players.

![Minecraft 26.4](https://img.shields.io/badge/Minecraft-26.4-5b8731?style=flat-square)
![Fabric](https://img.shields.io/badge/loader-Fabric-c9b28a?style=flat-square)
![Server side](https://img.shields.io/badge/players-nothing_to_install-7a5cc4?style=flat-square)
![MIT](https://img.shields.io/badge/license-MIT-3a8fb7?style=flat-square)

<img src="docs/images/ship_after.jpg" alt="A ship shown away from its quay, in a green outline, with a red outline where it still is" width="100%">

</div>

**Contents**

- For builders
  - [Four steps](#four-steps)
  - [One wand for everything](#one-wand-for-everything)
  - [Choose exactly what moves](#choose-exactly-what-moves)
  - [More than a move](#more-than-a-move)
  - [Know what will change](#know-what-will-change)
  - [A house or a whole district](#a-house-or-a-whole-district)
- [For server owners](#for-server-owners)
  - [Options](#options)
  - [Commands](#commands)
  - [Permissions](#permissions)
  - [Good to know](#good-to-know)
- [For developers](#for-developers)
- [Credits and license](#credits-and-license)

## Four steps

<table>
<tr>
<td width="50%"><img src="docs/images/ship_selection.jpg" alt="The ship at its quay, in a red outline"></td>
<td width="50%"><img src="docs/images/ship_after.jpg" alt="The ship turned and pushed away, in a green outline"></td>
</tr>
<tr>
<td align="center"><b>1. Outline it</b><br>Click its corners with the wand.</td>
<td align="center"><b>2. Push it</b><br>Take it and turn the wheel. Only you see it there.</td>
</tr>
<tr>
<td><img src="docs/images/ship_changes.jpg" alt="The blocks which go away in red, those which come in green"></td>
<td><img src="docs/images/ship_applied.jpg" alt="The ship in its new place, without any outline"></td>
</tr>
<tr>
<td align="center"><b>3. Compare</b><br>Before, after, or every change in color.</td>
<td align="center"><b>4. Apply it</b><br>Now everybody sees it. Not sure? Undo it.</td>
</tr>
</table>

## One wand for everything

`/cromlech wand` gives it to you, and it reminds you of all this in your inventory.

<img src="docs/images/wand.jpg" alt="The wand in the inventory, with what each click does" width="100%">

| Do this | To |
|:--|:--|
| Right click a block | Add a point |
| Left click | Remove the last point |
| Sneak + right click a point | Take it, then put it somewhere else |
| Sneak + left click a block | Leave this block out, or take it in again |
| Swap hands (F) | Go from before to after |
| Sneak + swap hands (F) | Change the shape: straight sides, diagonals or a box |
| Right click in the air | Take the frame, or the building in the view after: the wheel pushes it where you look |

To look at what comes after, you must be able to fly: creative or spectator mode. Everything also has its [command](#commands).

## Choose exactly what moves

- **A box or any outline**: two corners make a box, and three are enough for a building in an L. The sides stay straight
  along the blocks, and each point makes the outline more precise. Sneak + F changes to diagonals or to a box at once.
- **The right height**: it goes up to the first empty layer by itself, or from where to where you say.
- **Not the water, not the trees**: `/cromlech ignore minecraft:water` leaves a block alone everywhere, and a whole family with
  its tag, such as `#minecraft:leaves`.

The ship above leaves without the sea and without its quay.

## More than a move

- **Copy, turn, mirror**: `/cromlech copy`, `rotate` and `mirror`. The copies of chests and frames arrive empty: nothing
  exists twice.
- **Land which looks untouched**: `/cromlech ground heal` fills the hole a building leaves like the land around it, and holds the
  building up where it arrives.
- **Machines go along**: hoppers, repeaters, pistons in the middle of a push, carts and items on the ground keep what they were
  doing.
- **Show a friend**: `/cromlech share` lets another player look at your project, and only look.

## Know what will change

<img src="docs/images/report.jpg" alt="The window which counts the blocks added, removed and replaced" width="100%">

`/cromlech report` counts what will be added, removed and replaced before you say yes. It warns you when something would be
lost, or would not hold any more.

`/cromlech undo` puts everything back, even after a restart, and `/cromlech history` lets you pick an older change. If somebody
built there since, or took something away, it tells you before it goes on.

When a building moved again since, undoing the first move alone finds nothing to bring back. The mod lists the later changes of
the same place, and undoes them all once you agree. Doing them again works the same way.

Nothing ever exists twice: a block only comes back from where it is now. One which was mined, or which another player moved
further, stays away, and the mod tells you who moved it and with which change.

## A house or a whole district

<img src="docs/images/district.jpg" alt="A fortified district copied on the sea, next to the real one" width="100%">

Up to 4,096 blocks, a change is made at once. Above, and up to a million blocks, the server goes on while the blocks
are changed little by little: you follow the progress, and nobody can touch the place meanwhile.

---

# For server owners

1. Put the jar of the [latest release](https://github.com/quentingimenez/cromlech/releases) in `mods/`, next to
   [Fabric API](https://modrinth.com/mod/fabric-api). Polymer comes with it. Before the first release, `./gradlew build` makes the
   jar in `build/libs`.
2. Start the server. There is nothing else to set.

It also works in a single player world.

### Options

In `config/cromlech.properties`, read when the server starts.

| Option | Default | What it does |
|:--|:--|:--|
| `largest_selection` | `1000000` | Blocks a project may choose, air included, at most 2,000,000. A million takes about 1 GB of memory for a moment |
| `history_changes` | `100` | Changes which can be undone, those of all the players together |
| `history_megabytes` | `500` | Room they may take on the disk. The last one is always kept |

### Commands

All of them start with `/cromlech`.

| Command | What it does |
|:--|:--|
| `wand` | Gives the wand |
| `new [name]`, `open <name>`, `list`, `delete <name>` | Your projects |
| `share <player>`, `unshare <player>` | Lets somebody look at the project |
| `auto`, `straight`, `polygon`, `box` | What the points draw: chosen from them, straight sides, diagonals, or everything between them |
| `point [x y z]`, `point remove [number]`, `point clear` | Points without the wand |
| `height <bottom> <top>`, `height auto` | From where to where |
| `ignore <block>`, `unignore <block>` | Leaves a block or a tag alone |
| `move`, `copy` `<direction> [blocks]` or `<x> <y> <z>` | Where the building goes |
| `frame <direction> [blocks]` | Moves the outline and not the building |
| `rotate 90\|180\|270`, `mirror east_west\|north_south` | Turns it, or shows it in a mirror |
| `reset` | Back in place |
| `ground heal`, `ground leave` | Mends the ground, or leaves it as it is |
| `before`, `after`, `changes`, `hide` | What you look at |
| `outline before\|after on\|off\|<color>` | The outlines you see |
| `report`, `apply` | Counts what will change, then does it |
| `undo [number]`, `redo [number]`, `history` | Goes back, and forth |
| `confirm`, `cancel` | Answers a question without its window |

### Permissions

| Permission | For | What it allows |
|:--|:--|:--|
| `cromlech:use` | Operators of level 2 | Preparing projects: the world does not change |
| `cromlech:apply` | Operators of level 2 | Applying them, and undoing |
| `cromlech:copy` | Operators of level 2 | Applying a copy or `ground heal`, which make new blocks, or doing it again: `cromlech:apply` alone only moves |
| `cromlech:manage` | Operators of level 3 | Doing all of it with the projects of the others |

Looking at a project somebody shares with you needs no permission.

### Good to know

- A change is written on the disk before its first block. If the server crashes in the middle, the change is finished at the next
  start.
- A change waits until nobody is inside the outlines.
- Some blocks are bound to their place and cannot move. The mod tells you which one, and you can leave it out.
- An animal tied to a fence which moves loses its lead.
- Not tried yet: Bedrock players through Geyser, a full disk, and other mods which change the world.

# For developers

Java 25, Fabric with Mojang names, and [Polymer](https://github.com/Patbox/polymer).
What comes next, and the choices already made, are in the [roadmap](ROADMAP.md).

| Command | What it does |
|:--|:--|
| `./gradlew verify` | Every check: build, format, unit tests, properties, tests in a real server, known vulnerabilities, and the script which downloads Horizon (needs `python3`) |
| `./gradlew spotlessApply` | Formats the code |
| `./gradlew pitest` | Mutation testing of the geometry |
| `./gradlew runHorizon` | Plays with the newest build of [Horizon](https://github.com/horizon-rust/horizon) and takes pictures. Needs a screen |
| `./gradlew runClientGameTest` | The same in the game of Mojang |
| `./gradlew runCrash` | Kills the server in the middle of its changes, again and again, and checks that nothing is lost |
| `./gradlew pictures -Pdemo=<archive>` | Takes every picture of this page and the icon again |

**The pictures** are taken in the game, in [The Spruce City](https://www.curseforge.com/minecraft/worlds/the-spruce-city) 26.4: download
its archive, then give it to `pictures`. The scenes are in `ReadmeClientTest`. It needs a screen; without one, use `xvfb-run`
and the libraries of `.devcontainer/Dockerfile`.

To publish a version, raise `mod_version` in `gradle.properties`, merge it, then push the tag `v<mod_version>`: the jar is
released once `verify` and both games pass on it.

The texts are in `src/main/resources/data/cromlech/lang` (`data`, not `assets`: the server translates them for each player),
in English and in French.

# Credits and license

The city on the pictures is [The Spruce City](https://www.curseforge.com/minecraft/worlds/the-spruce-city), by **DeathDonkey1**. It is
not part of this project: all its rights are theirs.

The code is under the [MIT license](LICENSE). The jar also holds [libraries under their own licenses](licenses/README.md).
