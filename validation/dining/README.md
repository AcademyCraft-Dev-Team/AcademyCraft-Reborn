# Dining client validation

From the AcademyCraft root, after building the inverse reasoning mod:

```powershell
.\gradlew.bat runClientDev '-DisDev=true' -I validation/dining/client.init.gradle --offline --no-configuration-cache --console=plain
```

The script uses `../inverse-reasoning/neoforge-mod/build/libs/academy-inverse-reasoning-26.2.0-0.1.0-SNAPSHOT.jar`. Pass `'-PdiningAddon=D:\path\addon.jar'` for another build. The mod is a runtime dependency only; the additional classes belong to the `gametest` source set, not the shipped mod.

The default JEI runtime is `30.26.0.186` for NeoForge `26.2.0.70`. Use `-PdiningJei=30.11.0.66` to reproduce the original catalog runtime, whose GUI plugin references the removed `ContainerScreenEvent.Render.Foreground`. The default language is Chinese; `-PdiningLanguage=en_us` selects English. The first launch needs the relevant dependencies already cached when using `--offline`.

Each launch creates a fresh creative world under `run/dining-smoke/saves/dining-<uuid>` and exits automatically. No existing world is loaded. The client checks block and hotbar synchronization, empty and stocked table states, the `academy:all` creative tab and global creative search. It queries and opens three live JEI crafting pages by output: phase key, observation prism, and Misaka dining table.

After the empty-hand right click and `07-dining-menu.png`, the client sends a normal Shift-click (`QUICK_MOVE`) to remove the only four regular Misaka Towers. It waits for the client block entity's `food_visible=false` and verifies the authoritative server slots and player inventory before recording `07a-empty-menu.png` and `07b-empty-plate.png`. It then reopens the same table and Shift-clicks the stack back, verifies the reverse updates, and captures `07c-restocked.png` from the same camera. Both directions log `DINING_QUICK_MOVE`.

The server then fills all nine slots and the client checks the maximum stock display (`07d-capacity.png`). Add `-PdiningLanguage=en_us -PdiningScale=2 -PdiningNight=true` to check a second language, GUI scale and lighting condition.

Check `run/dining-smoke/logs/latest.log` for `DINING_SMOKE_PASS <uuid>` or `DINING_SMOKE_FAILED`. Only the current run's UUID is accepted by Gradle. Inspect the 15 screenshots from `run/dining-smoke/screenshots/01-overview.png` through `11-dining-table-recipe.png` for framing, geometry, textures, menu and recipe layout. Filenames are reused; check `DINING_CAPTURE` in the current log before relying on a screenshot after a failed run.
