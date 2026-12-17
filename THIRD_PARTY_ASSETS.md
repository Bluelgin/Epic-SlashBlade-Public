# Third-party assets

This list covers the replacement skill-point HUD audio. No creator endorsement is implied.

| Shipped cue | Exact archive member | Creator / license | Change |
| --- | --- | --- | --- |
| `gain.ogg` | `RPG Sound Pack/inventory/metal-small2.wav` | artisticdude / CC0 1.0 | 0.29 s; level −17 dBFS before encoding |
| `full.ogg` | `RPG Sound Pack/inventory/metal-ringing.wav` | artisticdude / CC0 1.0 | 0.46 s; level −15 dBFS before encoding |
| `stage.ogg` | `RPG Sound Pack/inventory/metal-small3.wav` | artisticdude / CC0 1.0 | 0.30 s; level −19 dBFS before encoding |
| `spend.ogg` | `OGG/drawKnife2.ogg` | Kenney Vleugels / CC0 1.0 | 0.32 s; level −18 dBFS before encoding |
| `denied.ogg` | `OGG/metalLatch.ogg` | Kenney Vleugels / CC0 1.0 | 0.21 s; level −23 dBFS before encoding |
| `release_reserved.ogg` | `RPG Sound Pack/battle/sword-unsheathe2.wav` | artisticdude / CC0 1.0 | 0.32 s; level −17 dBFS before encoding; no runtime trigger |

Destination for all six: `src/main/resources/assets/sb_ef_bridge/sounds/skill_points/`.
Each uses one existing sample only, with leading silence removal, a 90 Hz high-pass, short fades, mono conversion, level adjustment and 44.1 kHz Vorbis encoding. No synthetic notes or additional layers.

- artisticdude, [RPG Sound Pack (author release / license)](https://opengameart.org/content/rpg-sound-pack?destination=node%2F5311), [source ZIP](https://opengameart.org/sites/default/files/rpg_sound_pack.zip), SHA-256 `f80754a9c04854e30c9da89d0186540ad097309d98b41387b6e83029e2601421`.
- Kenney Vleugels, [RPG Audio (publisher release / license)](https://kenney.nl/assets/rpg-audio), [source ZIP](https://opengameart.org/sites/default/files/RPGsounds_Kenney.zip), SHA-256 `3ae398ad63e293f9c450bda22d5d81c3af69c74df66fc1400f33c012c0bbc231`. The ZIP contains Kenney's CC0 notice.
- [CC0 1.0 legal code](https://creativecommons.org/publicdomain/zero/1.0/legalcode). Attribution is included for provenance. These assets can be edited and redistributed with the mod under CC0.

## Classic blade trail

The following resources are copied byte-for-byte from Furia / flammpfeil's
[SlashBlade 1.12.2 branch](https://github.com/flammpfeil/SlashBlade/tree/1.12.2).
They are not offered under the bridge's GPL license.

| Packaged path (under `src/main/resources/assets/sb_ef_bridge/`) | Original Git blob SHA-1 |
| --- | --- |
| `model/util/trail.obj` | `6372d6abc47014b95d5b3e05fa2000ba0d9a2408` |
| `model/util/trail.png` | `42757d7c813b24967b29248b69cd783f627d15a1` |

See the [original terms and credits](LICENSES/SlashBlade-1.12.2-readme.txt)
([upstream](https://github.com/flammpfeil/SlashBlade/blob/1.12.2/src/main/resources/readme.txt)). No endorsement is implied.

## Dependencies

Minecraft, Forge, Epic Fight and SlashBlade Resharped are external dependencies;
their code and assets are not covered by the bridge's license. MixinExtras
Forge 0.5.3 is included as a separate, unmodified Jar-in-Jar dependency and
retains its [upstream MIT license](https://github.com/LlamaLad7/MixinExtras/blob/0.5.3/LICENSE).
