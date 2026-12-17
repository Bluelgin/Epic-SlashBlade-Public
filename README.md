# Epic SlashBlade / 史诗拔刀剑

Epic SlashBlade connects SlashBlade Resharped to Epic Fight on Minecraft
1.20.1 Forge. In supported battle-mode fights, SlashBlade's combo state
selects the next move; Epic Fight plays the motion and handles supported
combat interactions. Mining mode keeps the native controls.

**Source preview (0.5.9-alpha.1), not a stable binary release.**

## Build

Use JDK 17 and Gradle 8.1.1:

    gradle --no-daemon build

ForgeGradle resolves the dependencies. Use the assembled artifact in
build/libs, without the -thin classifier. Use the same bridge build on
the server and clients. The reviewed pins are Forge 47.4.4,
[SlashBlade Resharped 1.9.65](https://www.curseforge.com/minecraft/mc-mods/slashblade-resharped/files/8090912)
and [Epic Fight 20.14.17](https://www.curseforge.com/minecraft/mc-mods/epic-fight-mod/files/8049910).

## Preview controls

Tap the basic attack binding in Epic Fight battle mode for normal combos.
The Weapon Innate binding charges and releases supported Sword Arts.
Fresh configs enable full_native_actions and native_source_motion on
supported versions. Existing configurations can retain previous choices.
High latency, first person, paid Sword Arts, and add-on combat are not
exhaustively tested; use a copy of important saves for preview testing.

## License

Copyright © 2026 Bluelgin.

The bridge's original code is licensed under [GNU GPL v3 or later](LICENSE).
Earlier MIT permissions are unchanged; see the [legacy MIT notice](LICENSES/MIT-legacy.txt).

See
[third-party notices](THIRD_PARTY_ASSETS.md) for independently licensed
assets and dependencies. Required game/mod dependencies are not included
in this source snapshot. This is not an official Minecraft, SlashBlade
or Epic Fight release.
