# Write your own AI driver

- **What a bot is:** a small program that drives one car.
- **Its own process:** it runs separately, so a crash or hang never takes the game down.
- **How it talks:** over a local TCP socket, one JSON line per message ([PROTOCOL.md](PROTOCOL.md)).
- **Both games:** the same bot races in this Java game and the Unreal version ([unreal-racing-sim](https://github.com/fplatten/unreal-racing-sim)).

| Language | SDK | Baseline bot | Needs | Tested |
|---|---|---|---|---|
| Python 3.9+ | `python/racingsim_bot/` | `python/examples/baseline.py` | nothing else | yes |
| Java 21 | `java/src/racingsim/bot/` | `java/examples/Baseline.java` | nothing else | yes |
| C# | `csharp/Bot.cs` | `csharp/Baseline.cs` | .NET 8 SDK | not yet |
| Lua 5.3 / 5.4 / LuaJIT | `lua/racingsim_bot.lua` | `lua/baseline.lua` | LuaSocket (`luarocks install luasocket`) | not yet |

- **Same algorithm:** the four baselines use the same algorithm and the same numbers.
- **Lap times:** the Python and Java baselines lap the Grand Prix circuit in 120.32 s (Java game) and 120.01 s (Unreal).

## Quick start

1. **Start a race that waits for a bot.** Pick one:

   | Where | How |
   |---|---|
   | Headless (fastest) | `./gradlew botRace -Ptrack=grandprix -Plaps=1 -Popponents=7`, then wait for `Waiting for 1 bot(s)...` |
   | Java game | `./gradlew run -Pbots=4510 -Ptrack=grandprix`, or set `RACINGSIM_BOTS=4510` and run `RacingSim.exe` |
   | Unreal game | `RacingSim.exe -Bots=4510 -Track=grandprix` |

2. **Start your bot:**
   ```
   python bots/python/examples/baseline.py

   javac -d bots/java/out bots/java/src/racingsim/bot/*.java bots/java/examples/Baseline.java
   java -cp bots/java/out Baseline

   dotnet run --project bots/csharp

   cd bots/lua && lua baseline.lua
   ```
   - The port is 4510; set another with `--port N` or `RACINGSIM_BOTS=N`.
3. **The result:** the classification comes in the bot's `bye` message.
   - Headless options: `-Presults=out.json` writes it to a file, `-Pseed=N` races another mix of AI drivers, and `-Pstart=1` puts the bot on pole.

**In the games:**
- **From the menu:** on **BOT DRIVER**, Enter opens a file browser. Choose a `.py`, a trained `policy.json`, or an `.exe` / `.bat` / `.cmd` / `.jar`. The game starts it, and **BOT STARTS** puts it in your car or at a grid position.
- **Grid:** connect before the race starts. Each bot takes an AI car, from the back of the grid, and the menu lists the bots.
- **Your car:** to have a bot drive it, set `RACINGSIM_BOT_PLAYER=1` (Java) or pass `-BotPlayer` (Unreal).
- **Debug drawing:** `control.debug.lines` are drawn over the track.
- **No waiting:** nothing waits for a bot. If it goes quiet for 2 s, the built-in AI takes its car back.

## Writing a bot (Python)

```python
from racingsim_bot import Bot, Control

class MyBot(Bot):
    name = "MyBot"

    def on_track(self, track):           # once per race: the whole lap, every 5 m
        self.curv = [smp["curvature"] for smp in track.samples]

    def on_tick(self, st):               # 30 times a second
        car = st["car"]                   # s, d, speed, headingErr, yawRate, wheelsOnTrack, ...
        ahead = st["ahead"]               # [distance, curvature, minD, maxD] up to 300 m ahead
        steer = -0.8 * car["d"] / 5 - 1.5 * car["headingErr"]
        return Control(steer=steer, throttle=1.0 if car["speed"] < 60 else 0.0, brake=0.0)

MyBot().run()
```
- **Signs:** `d`, `headingErr`, `yawRate` and `steer` are **positive to the right**. Curvature is **positive for a left-hand bend**.
- **Track limits:** keep a wheel on the tarmac (about ±6.5 m from the centerline). All four off for 0.5 s cuts the power for 3 s. The bot is told with a `trackLimits` event.

## Making it faster

The built-in AI laps in about 114.6 s; the baseline takes 120.3 s.
- **A racing line:** plan one from the `track` message: wide on entry, the apex, wide on exit.
- **Better speed targets:** measure the real grip from `gLat` and `gLon`. `BRAKE_DECEL` is cautious.
- **Racecraft:** use the tow (`draft`), brake later than the car ahead down the inside, and watch `opponents[].ttc`.

## Training a bot

- **Where:** training runs headless in the Java game, in lockstep, so every race can be repeated.
- **Result:** the trained bot then races in both games.
- **Full guide:** [Train a bot](../README.md#train-a-bot) in the main README. The steps in short:
  1. **Install, once:**
     ```
     pip install gymnasium stable-baselines3 torch
     ./gradlew evalArgs
     ```
  2. **Train:**
     - **Your own code:** use `tools/train/racingsim_env.py`, a Gymnasium environment. Action `[steer, pedal]`, 125-float observation, reward for progress, penalties for mistakes.
     - **The ready-made PPO trainer:** `python tools/train/train_ppo.py --envs 8 --steps 3000000` learns to lap, cloned from the baseline. Then `--resume` with `--opponents 5,7,13 --strict ...` learns traffic.
  3. **Race it:** `python tools/train/policy_bot.py tools/train/runs/ppo-grandprix-<time>/policy.json`.
