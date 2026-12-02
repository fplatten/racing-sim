# Racing Sim

- 3D open-wheel racing in **jMonkeyEngine 3.9** + **Minie 9** (Bullet), Java 21.
- **Two tracks:**
  - a 2.5-mile banked **oval** for Indy cars: rolling start, pit stops;
  - a hilly 4.352-mile **Grand Prix circuit** for 1995-style Formula cars: standing start.
- Custom tire and aero physics at 240 Hz, drafting, up to 32 AI opponents with their own race craft.
- **Bot cars:** write your own AI driver in Python, Java, C# or Lua, race it, and train it ([below](#bot-cars-your-own-ai-drivers)).
- Unreal Engine port: [unreal-racing-sim](https://github.com/fplatten/unreal-racing-sim). The physics and bots are shared.

![Racing into Turn 1](docs/rubber-groove.png)

**[Watch the 30-second opening movie (MP4, 56 MB)](docs/opening-movie.mp4)**

## Download and run

- **Windows:** download `RacingSim-windows-x64.zip` from the [latest release](https://github.com/fplatten/racing-sim/releases/latest), unzip it and run `RacingSim.exe`.
  - No Java install is needed: it is a GraalVM native executable.
  - Keep the DLLs and the `lib` folder next to the exe.
- **From source:**
  ```
  ./gradlew run                          # race (PowerShell: .\gradlew.bat run)
  ./gradlew run -Ptrack=grandprix        # the Grand Prix circuit
  ./gradlew run -PplayerPaint=3          # another team's paint scheme (0-7 hand-made)
  ```
- **Native build:** needs GraalVM for JDK 21 and Visual Studio 2022 Build Tools (C++):
  ```
  GRAALVM_HOME=<graalvm dir> native-image/build.sh
  ```
  The configuration in `native-image/` was recorded by GraalVM's tracing agent.
- **No sound device:** the game runs silently instead of stopping. `-Dracingsim.silent` turns sound off.

## Tracks and cars

| | Oval | Grand Prix circuit |
|---|---|---|
| Length | 2.5 mi, four turns banked 9.2° | 4.352 mi (7,004 m), clockwise, 102 m of elevation |
| Car | 1995 Indy car: 780 kg, ~870 hp, ~235 mph | 1995 Formula car: 600 kg, ~700 hp, ~215 mph |
| Start | Rolling, three abreast | Standing, staggered two by two, five red lights |
| Pit stops | 0–3 mandatory | None (no pit lane) |
| Race length | 5 or 10 laps | 3 or 5 laps |

- `-Pcar=indy` or `-Pcar=f1` races either car on either track (`VehicleSpec`).
- **Formula car paint:** made-up 1995-style schemes with sponsor lettering and matching helmets, under a glossy clear coat. Yours is white and red.
- **Grand Prix circuit:** kerbs, grass run-off, barriers, wooded hills and grandstands. The AI drives a minimum-curvature racing line and brakes from grip, downforce and the slope.

## Race flow

1. **Splash screen** while the world loads.

   ![splash screen](docs/splash-screen.png)
2. **Menu:** Up/Down picks a setting, Left/Right changes it, Enter starts.
   - **Track:** OVAL or GRAND PRIX (rebuilds the world, keeps your other settings).
   - **Race length**, **opponents** (1–32), **starting position**, **pit stops** (oval only).
   - **Downforce:** SPEED (0) to CONTROL (10). More wing means more grip but less top speed: about 233 mph at 0, 213 at 10.
   - **Bot driver / bot starts:** race a bot file in your car or on the grid ([below](#race-a-bot)).
3. **Start:**
   - **Oval:** a rolling start at ~130 mph. The AI holds its lanes through Turns 1–2, then races.
   - **Grand Prix circuit:** go when all five red lights go out.
4. **Race:** the HUD shows the lap, the pit stops still due and the standings, with each AI's driver type and wing level.
   - **Esc** pauses: Enter leaves the race, Esc resumes.
5. **Results:** the classification updates as cars finish. A car that skipped a mandatory stop gets `PIT PENALTY`.

## Pit stops (oval)

![pit stop countdown](docs/pit-stop-countdown.png)

- **Lane:** take the pit lane at the exit of Turn 4 and stop in **your yellow box (17)**, on the start/finish line.
- **Countdown:** hold still for **8 s**; the crew holds the brakes. Leave early and the stop doesn't count.
- **Exit:** the pit exit lane rejoins the track at the exit of Turn 2 ([screenshot](docs/pit-stop-complete.png)).
- **AI cars** make the same stops, spread over the race and staggered so the lane doesn't jam.

## Controls

| Key | Action |
|---|---|
| `W` / `Up` | Throttle |
| `S` / `Down` | Brake (hold at a standstill for reverse) |
| `A` / `D`, `Left` / `Right` | Steer |
| Mouse wheel click | Mouse steering on/off |
| `E` / `Q` | Shift up / down |
| `T` | Automatic gearbox on/off (on by default) |
| `R` | Reset to the start/finish line |
| `C` | Chase cam / T-cam |
| `G` | High-quality post effects |
| `H` | Help line |
| `Esc` | Pause / leave the race; in the menu, quit |

### Racing wheel / gamepad

- **Plug and play:** XInput wheels and gamepads work at once.

  | Control | Action |
  |---|---|
  | Wheel / left stick | Steer |
  | Gas / right trigger | Throttle |
  | Brake / left trigger | Brake |
  | Paddles (RB / LB) | Shift |
  | `X` / `Y` | Gearbox / camera |
  | `Back` | Reset |
  | `Start` | Pause |
  | `A` / `B` | OK / back |
  | D-pad | Menus |

- **Other wheels** are read as raw axes: axis 0 steers, 1 is throttle, 2 is brake.
- **Remapping:** put a `controller.properties` file next to the exe. The log prints each controller's name and axes when it connects. See `RacingController` for every setting.
  ```properties
  mode=raw              # auto (default), gamepad or raw
  device=G29            # the first controller whose name contains this
  steer.axis=0
  throttle.axis=2
  brake.axis=3
  steer.gain=1.5
  steer.invert=false
  button.shiftUp=4
  button.shiftDown=5
  ```

## Bot cars: your own AI drivers

A bot is a separate program that drives one car over a local TCP socket (JSON lines).
- **Languages:** Python, Java, C#, Lua, or anything that can open a socket.
- **Both games:** the same bot races here and in the Unreal version.
- **Safety:** a bot that crashes or hangs can't take the game down. Its car goes back to the built-in AI.
- **Docs:** the SDKs and the full guide are in [bots/README.md](bots/README.md), the protocol in [bots/PROTOCOL.md](bots/PROTOCOL.md).
- **Download:** the release's `RacingSim-bot-sdk-<version>.zip` has the SDKs alone.

### Race a bot

**From the menu** (the easiest way):
1. **BOT DRIVER:** press Enter (or Right) to open the file browser and choose a bot file. Left removes it.

   | File | How it runs |
   |---|---|
   | `.json` | A trained policy (`policy.json` from training), run inside the game: no Python needed |
   | `.py` | With Python |
   | `.exe`, `.bat` / `.cmd`, `.jar` | As a program (`.jar` with `java -jar`) |

   - The game starts it, with `--port` set, and the status line shows when it has connected.
   - A program's output goes to `racingsim-bot.log` in the temp folder.
2. **BOT STARTS:** where it races: **YOUR CAR**, or a grid position (P1 = pole).
3. **Enter** on any other row starts the race.

**By hand**, for any number of bots:

1. **Start the game with the bot server on:**
   - packaged game: set `RACINGSIM_BOTS=4510`, then run `RacingSim.exe`;
   - from source: `./gradlew run -Pbots=4510 -Ptrack=grandprix`.
2. **Start your bot**, for example `python bots/python/examples/baseline.py`.
   - The menu lists connected bots.
   - Each takes an AI car, from the back of the grid.
   - `RACINGSIM_BOT_PLAYER=1` lets the first bot drive your car.
3. **Watch:** the lines a bot sends in `control.debug.lines` are drawn over the track.
4. **Lost bots:** if a bot goes quiet for 2 s, the built-in AI takes its car back.

**Scripted**, as if chosen on the menu: `RACINGSIM_BOT_FILE=<file>` and `RACINGSIM_BOT_SLOT=<0 your car | grid position>` (with the screenshot helpers below).

**Headless**, as fast as the CPU allows:
```
./gradlew botRace -Ptrack=grandprix -Plaps=3 -Popponents=7 [-Pseed=42] [-Pstart=1] [-Presults=out.json]
```
- Start the bot once the race prints `Waiting for 1 bot(s)...`.
- Lockstep: the race waits for every answer, so the same seed gives the same race.
- `-Presults` writes the classification (lap times, contacts, track limits) as JSON.

### Train a bot

- Training runs headless in this Java game only, because only it runs faster than real time.
- A trained bot races in both games.
- **Setup, once:**
  ```
  pip install gymnasium stable-baselines3 torch
  ./gradlew evalArgs
  ```
- **Your own learning code:** use the Gymnasium environment `tools/train/racingsim_env.py`.
  ```python
  from racingsim_env import RacingSimEnv
  env = RacingSimEnv(track="grandprix", opponents=7, port=4600)  # starts its own headless race
  obs, info = env.reset()                    # the car is put somewhere on the lap
  obs, reward, terminated, truncated, info = env.step([steer, pedal])   # pedal > 0 throttle, < 0 brake
  ```
  - **Observation:** 125 floats: the car's state, the track ahead (300 m), 19 wall rays and the 8 nearest opponents.
  - **Reward:** metres of progress, less penalties for going off the tarmac, contacts, track limits and crashes.
  - **Several at once:** run environments side by side on different ports.
- **The ready-made trainer:** neural nets trained with PPO, in `tools/train/train_ppo.py`.
  1. **Learn to lap:** clone the baseline bot, then train solo.
     ```
     python tools/train/train_ppo.py --envs 8 --steps 3000000
     ```
  2. **Learn to race in traffic,** from the model step 1 saved:
     ```
     python tools/train/train_ppo.py --envs 8 --steps 4000000 --resume tools/train/runs/ppo-grandprix-<time>/final.zip \
         --opponents 5,7,13 --lr 1e-4 --strict --off-cost 3 --contact-cost 40 --limits-cost 80 \
         --hot-starts 0.3 --pack-starts 0.4 --log-std -3
     ```
  - **The options:**

    | Option | Effect |
    |---|---|
    | `--strict` | Track limits end the episode; contacts and crashes cost more |
    | `--hot-starts` | Replays the places it last made a mistake, at race pace |
    | `--pack-starts` | Starts right behind an AI car |
    | `--log-std` | Less action noise, so training sees what the deployed policy does |

  - **Output:** each run saves to `tools/train/runs/ppo-<track>-<time>/`: checkpoints every 400k steps, `final.zip` and `policy.json` (the weights).
  - **The reward isn't a reliable guide:** judge a model by racing it. Earlier checkpoints are sometimes better than the final one.
- **Race the trained driver,** in either game or in `botRace`:
  ```
  python tools/train/policy_bot.py tools/train/runs/ppo-grandprix-<time>/policy.json --port 4510
  ```
  It prints each lap, crash and track-limits penalty.
- **Results so far** (20 races against 7 built-in AI cars):
  - about 103 s laps against the built-in AI's 114.6 s, and 20 wins out of 20;
  - but ~1.7 contacts and ~0.9 track-limits penalties a race, against the AI's ~0.8 and ~0.05.

## Built-in AI

- **Race craft:**
  - **Racing line:** single file, passing from the tow, but only where the pass can be finished before the next turn. Three wide is rare.
  - **Grand Prix circuit:** passes down the inside on the brakes.
  - **Driver types:** rookies, regulars and veterans, each with its own wing level.
- **Avoiding you:**
  - It predicts your path from your lateral speed.
  - It keeps its stopping distance and swerves in an emergency.
  - It leaves you more room than other AI cars, and rejoins safely after a crash.
- **Parameters:** `src/main/resources/AI/<track>.properties` (`ai/AiParams.java`), also read by the Unreal game.
  - `-PaiSling=2`-style properties override one value; `-PaiParams=<file>` loads a set.
- **Tuning:** CMA-ES over batches of headless 14-car races. It uses only the standard library.
  ```
  python tools/train/tune_ai.py --track grandprix --generations 25 --workers 10
  python tools/train/tune_ai.py --track grandprix --evaluate src/main/resources/AI/grandprix.properties --seeds 100-109
  ```
  - **The cost:** the average best lap, plus penalties for contacts, crashes, abandoned passes and emergency swerves, less a reward for completed passes.

## Track limits (Grand Prix circuit)

- **Offence:** all four wheels off the tarmac for more than 0.5 s at racing speed.
- **Penalty:** power cut to 20% for 3 s, with a TRACK LIMITS message on the HUD.
- **Who:** every car (you, the AI, bots). It counts again only after the car is back on the tarmac.

## Headless checks

```
./gradlew simCheck [-Ptrack=grandprix] [-Pplayer=ai|passive|erratic|reset|grass|pit|pitplayer] [-Pcars=8] [-Plaps=5] [-Pseed=N] [-Presults=out.json]
./gradlew carCheck [-Pcar=f1]   # 0-60 / 0-100 mph, the stop from 200 mph, the top speed
./gradlew wallCheck             # 54 wall hits: how high the car is thrown, flips
./gradlew audioDump -Pout=<dir> # the synthesized sounds as WAV
```
- **`simCheck`** prints the lap times, contacts and classification, plus the AI's race craft: time off line, passes started, done and abandoned, and lead changes.
- **Tuning overrides** (`-PaiGrip=`, `-PaiSling=`, `-PaiBrakeGrip=` …, see `ai/AIDriver.java`) work for `run` too.

## Packages

| Package | Contents |
|---|---|
| `track` | `TrackSpline` (`(s, d)` track coordinates), `TrackLayout`, `TrackBuilder` (oval), `GrandPrixBuilder` + `Terrain` (Grand Prix circuit), `Scenery`, `GroundShade`, `PitLane`, `LapTracker` |
| `physics` | 240 Hz fixed step, Pacejka tires, aero, drafting (60 m wake cone, up to 35% less drag) |
| `vehicle` | Raycast suspension, powertrain, brakes, `Gearbox`, `VehicleSpec`, car models, liveries |
| `ai` | `AIDriver`, `RacingLine`, `SpeedProfile`, `AiParams` |
| `bot` | Bot server, sensors, `ExternalDriver`, headless `BotRace` |
| `app` | `Main`, `RaceApp`, `RaceDirector`, camera, environment |
| `ui` | HUD, menu, splash screen |

## Visuals and assets

![Race start](docs/race-start-realistic.png)

- **Art:** all of it is generated by scripts in **Blender 5.2** (headless) and committed under `src/main/resources`:
  ```
  blender --background --factory-startup --python blender/make_car.py   # also make_f1_car, make_props, make_crowd, make_foliage, make_textures, make_sky
  python blender/make_decals.py                                          # sponsor lettering (Pillow)
  ```
- **Liveries:** painted at build time by `bakeLiveries`, so loading takes ~25 ms instead of 1.5 s.
  - Indy cars: `LiveryPainter`, `SponsorArt`, `HelmetPainter`.
  - Formula cars: `MatDefs/Livery.frag`, painted from the position on the car.
- **Rendering:** PBR with sky lighting, a clear coat on the paint, 4096 shadow maps, SSAO, light shafts, bloom, filmic tone mapping, color grade and FXAA.
- **Surroundings:**
  - ~3,500 trees round the oval and ~10,500 in the Grand Prix circuit's hills;
  - grandstands, mown lawns;
  - a rubber groove along the racing line;
  - asphalt wear painted per vertex, so it never repeats ([groove](docs/rubber-groove-apex.png), [woods](docs/woods-back-straight.png)).
- **Tire smoke** from sliding, lock-ups and wheelspin ([screenshot](docs/tire-smoke.png)).
- **Sound:** synthesized at start-up (`audio/SoundSynth`), no audio files.
  - A V8 that follows the rpm;
  - tire squeal past the grip peak;
  - wind;
  - Doppler-shifted AI engines.

### Screenshot and movie helpers (environment variables)

- `RACINGSIM_AUTOSHOT=<dir>` + `RACINGSIM_SHOT_TIMES="6,12"`: take screenshots, then exit.
- `RACINGSIM_SHOT_CAM=tcam|sun|profile|helmet|distance,side,height`, `RACINGSIM_SHOT_SKID=<yaw rate>`.
- `RACINGSIM_MOVIE=<file.avi>`: record the 30 s opening movie.
  - `RACINGSIM_MOVIE_LAP=1` records a full lap instead.
  - Convert it with `blender --background --factory-startup --python blender/avi_to_mp4.py`.
- **Presets:** `RACINGSIM_OPPONENTS`, `RACINGSIM_START`, `RACINGSIM_LAPS`, `RACINGSIM_DOWNFORCE`, `RACINGSIM_PITS`, `RACINGSIM_SHOT_MENU=1`, `RACINGSIM_AUTOPILOT=1`, `RACINGSIM_PIT_DEMO=1`.

## Physics notes

- **Walls push sideways only** (`physics/WallContactFilter`). Without that, a 15° hit at 100 m/s threw a car 23 m up.
- **Crash energy:** `VehiclePhysics.absorbImpact` keeps only 20–25% of an impact's roll, pitch and lift kick. In the 54 `wallCheck` hits, the car now rises at most 0.36 m.
- **Recovery:** the car is put back on track if it is stuck outside the walls for 3 s, upside down for 2 s, or below the world.
- **Ground:** off the track it is grass, with 55% of the asphalt's grip.
- **Drafting:** a trailing car loses up to 14% of its front downforce, so it understeers in a tow.
