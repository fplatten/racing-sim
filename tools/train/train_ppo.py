"""Trains a neural driver with PPO in the headless Java race (tools/train/racingsim_env.py).

    pip install gymnasium stable-baselines3 torch
    ./gradlew evalArgs
    python tools/train/train_ppo.py --envs 8 --steps 3000000 [--clone 200000] [--opponents 0]

1. Warm start (--clone N): N steps of the baseline bot's driving are recorded through the env and
   the policy's mean action is fitted to them (behaviour cloning), so PPO starts from a car that
   already gets round instead of one that spins at the first corner.
2. PPO on --envs races side by side (one JVM each, ports 4600 + i), from random places on the lap
   (curriculum: solo first; --opponents adds built-in AI traffic once it laps cleanly).
3. Checkpoints and the final model go to tools/train/runs/ppo-<time>/; the policy's weights are also
   written as policy.json (layer sizes, weights, biases, the tanh activation) for a dependency-free
   forward pass in the games.

Needs the packages above (about 2 GB with torch). See "Train a bot" in the README for a traffic round.
"""
import argparse
import json
import os
import sys
import time

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
sys.path.insert(0, os.path.dirname(__file__))


def make_env(rank, track, opponents, strict=False, off_cost=0.5, contact_cost=None, limits_cost=None, hot_starts=0.0, pack_starts=0.0):
    """opponents: one number, or a list cycled over the envs (e.g. 0,3,5,7: a mix of solo laps and traffic)."""
    counts = [int(x) for x in str(opponents).split(",")]
    n = counts[rank % len(counts)]

    def _f():
        from racingsim_env import RacingSimEnv
        return RacingSimEnv(track=track, port=4600 + rank, opponents=n, seed=rank, strict=strict, off_cost=off_cost,
                            contact_cost=contact_cost, limits_cost=limits_cost, hot_starts=hot_starts,
                            pack_starts=pack_starts)
    return _f


def record_baseline(env, steps):
    """(obs, action) pairs of the baseline bot driving through the env."""
    sys.path.insert(0, os.path.join(ROOT, "bots", "python", "examples"))
    sys.path.insert(0, os.path.join(ROOT, "bots", "python"))
    from baseline import Baseline
    pilot = Baseline()
    obs_l, act_l = [], []
    obs, _ = env.reset()
    pilot.welcome, pilot.lane = env.welcome, env.state["car"]["d"]
    for _ in range(steps):
        c = pilot.on_tick(env.state)
        a = [c.steer, c.throttle - c.brake]
        obs_l.append(obs)
        act_l.append(a)
        obs, _, term, trunc, _ = env.step(a)
        if term or trunc:
            obs, _ = env.reset()
            pilot.lane = env.state["car"]["d"]
    return obs_l, act_l


def clone(model, obs_l, act_l, epochs=20):
    import numpy as np
    import torch
    pol = model.policy
    obs = torch.as_tensor(np.asarray(obs_l, dtype=np.float32), device=pol.device)
    act = torch.as_tensor(np.asarray(act_l, dtype=np.float32), device=pol.device)
    opt = torch.optim.Adam(pol.parameters(), lr=1e-3)
    for ep in range(epochs):
        perm = torch.randperm(len(obs))
        total = 0.0
        for i in range(0, len(obs), 512):
            idx = perm[i:i + 512]
            dist = pol.get_distribution(obs[idx])
            loss = ((dist.distribution.mean - act[idx]) ** 2).mean()
            opt.zero_grad()
            loss.backward()
            opt.step()
            total += float(loss) * len(idx)
        print(f"clone epoch {ep}: mse {total / len(obs):.4f}", flush=True)


def export(model, path):
    """The actor (policy_net + action_net) as plain JSON: [{w: [[..]], b: [..], act: "tanh"|"none"}]."""
    layers = []
    mods = [m for m in model.policy.mlp_extractor.policy_net if hasattr(m, "weight")]
    for m in mods:
        layers.append({"w": m.weight.detach().cpu().tolist(), "b": m.bias.detach().cpu().tolist(), "act": "tanh"})
    a = model.policy.action_net
    layers.append({"w": a.weight.detach().cpu().tolist(), "b": a.bias.detach().cpu().tolist(), "act": "none"})
    with open(path, "w") as f:
        json.dump({"obs": "racingsim_env.observe v1", "layers": layers, "clip": [-1, 1]}, f)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--track", default="grandprix")
    ap.add_argument("--envs", type=int, default=8)
    ap.add_argument("--steps", type=int, default=3_000_000)
    ap.add_argument("--clone", type=int, default=200_000)
    ap.add_argument("--opponents", default="0", help="AI cars per env: 5, or a list cycled over the envs: 0,3,5,7")
    ap.add_argument("--resume", help="a saved model (.zip) to go on training (no cloning then)")
    ap.add_argument("--lr", type=float, default=3e-4)
    ap.add_argument("--strict", action="store_true", help="track limits end the episode; harder contact / crash penalties")
    ap.add_argument("--off-cost", type=float, default=0.5, help="reward lost per step with two or more wheels off the tarmac")
    ap.add_argument("--contact-cost", type=float, help="reward lost per contact (default 5, strict 10)")
    ap.add_argument("--hot-starts", type=float, default=0.0, help="share of episodes started just before a recent mistake")
    ap.add_argument("--pack-starts", type=float, default=0.0, help="share of episodes started right behind an AI car")
    ap.add_argument("--log-std", type=float, help="set the policy's action noise (log std) when resuming")
    ap.add_argument("--limits-cost", type=float, help="reward lost per track-limits penalty (default 10, strict 30)")
    args = ap.parse_args()

    from stable_baselines3 import PPO
    from stable_baselines3.common.callbacks import CheckpointCallback
    from stable_baselines3.common.vec_env import SubprocVecEnv, VecMonitor

    run = os.path.join(ROOT, "tools", "train", "runs", f"ppo-{args.track}-{time.strftime('%Y%m%d-%H%M%S')}")
    os.makedirs(run, exist_ok=True)
    venv = VecMonitor(SubprocVecEnv([make_env(i, args.track, args.opponents, args.strict, args.off_cost,
                                       args.contact_cost, args.limits_cost, args.hot_starts, args.pack_starts) for i in range(args.envs)]))
    policy_kwargs = dict(net_arch=dict(pi=[128, 128], vf=[256, 256]), log_std_init=-1.0)
    if args.resume:
        model = PPO.load(args.resume, env=venv, custom_objects={"learning_rate": args.lr})
        if args.log_std is not None:
            import torch
            with torch.no_grad():
                model.policy.log_std.fill_(args.log_std)
    else:
        model = PPO("MlpPolicy", venv, n_steps=1024, batch_size=4096, gamma=0.995, gae_lambda=0.95,
                    learning_rate=args.lr, ent_coef=0.0, clip_range=0.2, policy_kwargs=policy_kwargs, verbose=1)
        if args.clone > 0:
            from racingsim_env import RacingSimEnv
            env = RacingSimEnv(track=args.track, port=4590, seed=99)
            try:
                obs_l, act_l = record_baseline(env, args.clone)
            finally:
                env.close()
            clone(model, obs_l, act_l)
    model.learn(args.steps, callback=CheckpointCallback(max(400_000 // args.envs, 1), run, name_prefix="ppo"))
    model.save(os.path.join(run, "final"))
    export(model, os.path.join(run, "policy.json"))
    venv.close()
    print("saved", run)


if __name__ == "__main__":
    main()
