# Beam erosion gameplay and timing checks

Run from the repository root with JetBrains Runtime 25. On the first run, supply the directory containing `level.dat` for a closed, disposable test world via `-PerosionWorldTemplate`. The fixture copies it into its own run directory. Subsequent runs use that copy.

```powershell
.\gradlew.bat runClientBeamErosion '-DisDev=true' -PerosionLoad -PerosionFourCore -PerosionMotion -I validation/beam_erosion/client.init.gradle '-PerosionWorldTemplate=D:\fixtures\test' --no-configuration-cache
```

The client waits for world entry and for the prepared terrain to render. It then holds one maximum-range cannon cast through 600 ticks of player movement and 600 ticks of turning. The server checks beam identity, damaged surface cells across chunks, fresh damage after turning and the end of erosion after release. Both phases require every sampled server tick to take less than 40 ms.

The four-processor profile uses a 4 GiB game heap, render distance 6, simulation distance 5 and minimal particles. On Windows it also pins the game process to at most four allowed logical processors. Run on the target PC to measure its actual CPU and graphics hardware. Timing covers integrated-server tick events. Frame time is a separate measurement.

| Scenario | Properties after `-DisDev=true` | Report |
| --- | --- | --- |
| One held cast, walking and turning | `-PerosionLoad -PerosionFourCore -PerosionMotion` | `run/beam-erosion-motion/erosion-perf.txt` |
| Two vertical paths through solid terrain at maximum range | `-PerosionLoad -PerosionFourCore` | `run/beam-erosion-four-core/erosion-perf.txt` |
| Gameplay, collision, cooling and recovery | none | `run/beam-erosion-smoke/erosion-result.txt` |

Each run writes `erosion-result.txt` alongside its report. Timing reports include the peak and count of ticks at or above 40 ms. The motion report also includes slow-tick stack samples when available.

To replay a saved entity fragment after its source has disappeared, launch the dedicated validation client with a world saved near that fragment.

```powershell
.\gradlew.bat runClientBeamErosion '-DisDev=true' -PerosionReplay '-PerosionReplayType=minecraft:creeper' '-PerosionWorldTemplate=D:\fixtures\detached-body' -I validation/beam_erosion/client.init.gradle --no-configuration-cache
```

The fixture opens its copy under `run/beam-erosion-replay/saves/test`, waits for the scene to load, then checks that a fragment whose source is absent produces a textured mesh. Further runs reuse the copy.
