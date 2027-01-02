# Roadmap

Where Cromlech stands, what comes next, and the choices already made. What the mod does today is in the
[README](README.md).

## Done

1. The project, `verify`, the CI and the workspace.
2. Shapes: box, straight sides and polygon. The points tell between the first two unless the player says otherwise.
3. Projects, wand, commands, outlines.
4. The preview, before and after, which only the player sees.
5. Report, apply, undo, redo, history, and recovery after a crash.
6. Copy, turn, mirror and `ground heal`. Machines keep working while they are moved.
7. Large sizes: up to a million blocks while the server keeps running.
8. Sharing a project to look at it, texts in English and in French, and the README with pictures.
9. A permission of its own to copy, whatever the blocks. To move them, and to undo a copy, `apply` stays enough.
10. Undoing a change takes the later ones of the same place along, and so does doing it again.
11. Nothing exists twice after an undo, whoever did what in between. Each block is followed from one change to the next:
    when some are missing, the report tells which change moved them on, and whose it is.

## Next

### Trial of the large sizes

A large building was never moved in a real game yet, only in the tests. To try: push it with the wand, apply it, open a
chest and walk in meanwhile, then undo.

### Menus

- One window from which everything can be done without typing a command. Today there are windows for the projects, the
  report, the questions and the history.
- The outlines "before" and "after", each on or off and with its own color among 16, kept for each player. The command
  `outline` already does it.
- Turn and mirror from the menu.

### Access for an AI

The mod is complete without it, and nothing in the menus depends on it.

- An MCP server inside the mod, over the HTTP server of Java: no library to add. Off by default, on the local address by
  default, with a token, a limit on the size of a request, and a check of the `Origin` header.
- It goes through `operation/`, like the commands and the menus: the same rights, limits and checks.
- Three levels for a token: `read`, `propose` (a player says yes in the game, the default) and `control`. A free command
  is a separate right, off by default. Everything it does is written in a log.
- Tools: read the world, drive a project, choose blocks one by one as a `ChangeSet`, ask a player a question.
- What it reads is not trusted: property tests and fuzzing. To try too: a wrong token, a wrong level, a huge or broken
  request, two at once, a busy server.
- Then a skill which reads what a player chose, finds what sticks out, prepares the change and lets the player decide.

### First release

- A full trial on a copy of a real server, then on the server itself.
- To decide: publishing on Modrinth, a check which starts the published jar, and checksums of the dependencies in
  Gradle.

### Later

Proposals with comments and votes, brushes, paths, free shapes, finding a building by itself, a cost in survival, and
`.schem` or `.litematic` files.

## Choices to keep

- **What is shown is what is done.** The preview, the report, apply and undo all read the same `ChangeSet`. When the
  world changed since, it is worked out and shown again.
- **`core/` knows nothing of the game**, so that properties and mutation testing reach all of it.
- **A small change is made in one tick**: spread, a chest could be emptied while it is half moved. Above 4,096 blocks,
  its place stands still. The history is always written before the first block.
- **A copy arrives empty**, or items would exist twice.
- **Copying is a right of its own**, as it makes more of what is there. The command is still `apply`: the project knows
  whether it moves or copies. `ground heal` needs this right too: the dirt it makes can be dug out, again and again.
- **A change is undone with those which came after it at the same place**, or what moved twice would not be found. The
  player sees the list first, and can always say yes: what is missing is told, not refused. What other players did is not
  in the list without the permission `manage`.
- **A block which was moved is never made again from the history**: it is taken from where it is, or it does not come
  back. Only what the change itself destroyed comes from the history, and once. The list above and the trail of a block
  help the player; nothing relies on them for this.
- **Nothing goes in the chat which a window can show**, and an old message must not start anything again.
- **The players need no mod.** Everything goes through what the game already understands.
- **The repository is public.**

## How the work is done

- Test first and see it fail, then break the code on purpose to see the test catch it.
- `./gradlew verify` before every merge. The preview also has to pass in Horizon and in the game of Mojang, and
  `runCrash` after any change to `apply/`.
- One review by somebody else for each part, before it is tried in the game. The reviewer fixes what they prove on a
  branch of their own; it is read again and checked again before it is merged.
- The game plays each test at a random place. A test which fails once in a while may depend on where the edge of a chunk
  falls: try the 16 positions before calling it chance. A slow machine is the other usual cause: try with one processor.

## Known limits

- Finishing a very large change after a crash, or putting it back after a failure, is still done in one tick. This is why
  a project may not choose more than 2,000,000 blocks.
- With a million blocks, a few ticks of the mod last up to 68 ms. Almost all of them stay within 16 ms.
- A block which a machine pushes out of the outlines stays there after an undo, and is told as missing.
- When some blocks are missing, each change of a list asks about them again.
- A change which was undone while everything was elsewhere has nothing left to do again: the building is then moved by
  hand.
- Apply with `ground heal` makes dirt and grass for the hole, hence the right to copy. Undo takes them away, but what was
  dug out of them before stays with whoever dug.
- While a large change is made, `/data`, `/item` and `/loot` on its containers are lost.
- `ground heal` may smooth rough ground by a block or two, and water may spread beside a pond.
- Not tried: consoles through Geyser, a full disk, other mods which change the world.
