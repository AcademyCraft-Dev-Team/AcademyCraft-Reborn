# Vector study client validation

Build the inverse reasoning add-on first. From the AcademyCraft root with JBR 25:

```powershell
.\gradlew.bat runClientDev '-DisDev=true' -I validation/vector-study/client.init.gradle --offline --no-configuration-cache --console=plain
```

The script adds the sibling add-on jar and JEI `30.26.0.186` at runtime. Only the `gametest` source set sees the validation driver. The default jar is `../inverse-reasoning/neoforge-mod/build/libs/academy-inverse-reasoning-26.2.0-0.1.0-SNAPSHOT.jar`. Override with `-PvectorStudyAddon=...` or `-PvectorStudyJei=...`. For an English UI at another scale add `-PvectorStudyLanguage=en_us -PvectorStudyScale=2`.

Each run starts a new integrated world under `run/vector-study-smoke/saves/vector-study-<uuid>`. The player uses the server's operator opt-in and ordinary skill grant. The driver checks eight registered rewards, exclusion from batch learning, refusal of unearned grants and sixteen precision nodes. It clicks the library and study controls, records two complete pulses on one repeater, tests a wrong answer and duplicate correct submissions, and checks one 40 CP charge and the award at exactly 100 server ticks. A separate non-player actor must have explicit permission to arm Temporal Hold.

For T2 the player registers a clock, arms the earned T1 skill for free and throws a snowball upward. The driver checks a single 12 CP charge on the fourth completed update, ten stationary ticks, ten moving ticks and the synchronized observation traces. The default run stops at the unanswered T2 question.

## Optional joint study

Add `-PvectorStudyJoint=true`. After T1 and T2 the driver selects S1, sends the normal `ARM` packet, throws an ender pearl and moves sideways 2.5 blocks during its flight. Both the server journal and the unanswered client quiz must agree with the launch point, pre-teleport position and arrival (`12a-pearl-clue.png`, `12b-pearl-quiz.png`). No S1 answer is submitted.

Only after these observations pass, the driver checks the current run's UUID and world path and seeds **only** the prerequisite grants for S1, S2, S3, T2, T3 and T4 in that disposable world. These are not tests of earning those six skills. The fixture supplies extra CP capacity and requires a pristine JOINT record.

The driver selects the joint study and enables exit stasis in the UI. A real S3 cast connects a northbound entrance to an eastbound exit. One snowball must cross, trigger T3, pause and resume without changing identity. The driver checks the separate 36 and 60 CP charges, compares repeated frames to the observed pause and places the jump, turn and pause markers. It never writes or submits the joint study result.

The driver then clicks back to the effect library and opens the entity library. `VECTOR_STUDY_FONT` confirms that all three screens use `AcademyGuiFont.get()` after the font repository is ready.

## Optional precision operations

Add `-PvectorStudyPrecision=true` to include the joint study above and submit its real answer in the UI. After the joint reward arrives, the client checks both common palette families and their exact eight members each. No capabilities are injected into the compiler. The driver runs unsaved graphs through `AbilityProgramService` using the player's learned skills, including shared factor nodes for action inputs and query outputs.

S1 checks that both legacy node IDs produce `MIGRATION_REQUIRED` and that the palette instead offers direct write and measurement nodes. A graph selects the right half of a double chest and requests an upward translation by three blocks. With just the left destination obstructed, it must return a failure without changing either inventory or charging CP. An absolute preview is free, the relative retry moves both halves for 20 CP, and a duplicate hits cooldown. The server input handler checks missed, canceled, replaced and locked targets. A separate graph explicitly targets the caster. A non-player actor first fails without a skill, then moves itself with a grant. After marking it hostile, the player must not be able to move it through a wall. Inspect `18b-translation-preset-<language>.png` and the `VECTOR_STUDY_S1_MIGRATION`, `VECTOR_STUDY_S1_BLOCK`, `VECTOR_STUDY_S1_MANUAL`, `VECTOR_STUDY_S1_SELF` and `VECTOR_STUDY_S1_MOB` markers. The other seven graphs still check opening, inspecting and closing sessions, including rate changes and both indexed motion previews.

The proof of the joint award is `18a-joint-earned.png`. The driver then opens the live editor after the entity library, scrolls and clicks both common families, and captures `20-precision-actions.png` and `21-precision-observations.png`. It adds the S1 measurement node, scrolls the inspector as needed and edits the Z field. Check `22-translation-inspector-<language>.png` and `VECTOR_STUDY_S1_INSPECTOR`.

Add `-PvectorStudyKeys=true` alongside `-PvectorStudyPrecision=true` for the manual input path. Keep the client focused and use the default binding and preset in this isolated profile. The driver presses keypad 1, scrolls up twice, captures `23-translation-aim-<language>.png`, then releases the key. The source must remain in place until release and arrive three blocks higher (`VECTOR_STUDY_S1_KEYPAD`).

## Results

Check `run/vector-study-smoke/logs/latest.log` for `VECTOR_STUDY_SMOKE_PASS <uuid>` or `VECTOR_STUDY_SMOKE_FAILED`. Gradle accepts only the current run ID. Review `run/vector-study-smoke/screenshots/01-library.png` through `12-rate-quiz.png`, plus `13-joint-topics.png` through `19-entity-library.png` in joint mode. Filenames are reused; confirm the current log contains the corresponding `VECTOR_STUDY_CAPTURE` lines.
