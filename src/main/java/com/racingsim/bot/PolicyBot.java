package com.racingsim.bot;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * A trained driver ({@code policy.json} from tools/train/train_ppo.py) run inside the game, with no
 * Python: an ordinary bot that connects to the game's own bot server. It is the Java version of
 * tools/train/policy_bot.py: the same observation as racingsim_env.observe and the same forward pass
 * (tanh hidden layers, a linear output, clipped to -1..1), giving {@code [steer, pedal]}.
 *
 * <pre>java -cp ... com.racingsim.bot.PolicyBot policy.json [--port 4510] [--name Neural]</pre>
 */
public final class PolicyBot implements Runnable {

    public static final int OBS_SIZE = 14 + 20 * 3 + 19 + 8 * 4;

    private final double[][][] weights;
    private final double[][] biases;
    private final boolean[] tanh;
    private final String name;
    private final int port;
    private volatile boolean stopped;
    private volatile Socket socket;
    private volatile String error;

    private PolicyBot(double[][][] w, double[][] b, boolean[] tanh, String name, int port) {
        this.weights = w;
        this.biases = b;
        this.tanh = tanh;
        this.name = name;
        this.port = port;
    }

    /** Reads a policy.json: {@code {"layers":[{"w":[[..]],"b":[..],"act":"tanh"|"none"}, ...]}}. */
    @SuppressWarnings("unchecked")
    public static PolicyBot load(Path file, String name, int port) throws IOException {
        Object v;
        try {
            v = Json.parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            throw new IOException("not a policy file: " + e.getMessage());
        }
        if (!(v instanceof Map<?, ?> m) || !(m.get("layers") instanceof List<?> layers) || layers.isEmpty()) {
            throw new IOException("not a policy file (no \"layers\")");
        }
        int n = layers.size();
        double[][][] w = new double[n][][];
        double[][] b = new double[n][];
        boolean[] act = new boolean[n];
        int inputs = OBS_SIZE;
        for (int k = 0; k < n; k++) {
            Map<String, Object> layer = (Map<String, Object>) layers.get(k);
            List<Object> rows = (List<Object>) layer.get("w");
            List<Object> bias = (List<Object>) layer.get("b");
            w[k] = new double[rows.size()][];
            b[k] = new double[rows.size()];
            for (int r = 0; r < rows.size(); r++) {
                List<Object> row = (List<Object>) rows.get(r);
                if (row.size() != inputs) throw new IOException("layer " + k + " expects " + row.size() + " inputs, not " + inputs);
                w[k][r] = new double[row.size()];
                for (int c = 0; c < row.size(); c++) w[k][r][c] = (Double) row.get(c);
                b[k][r] = (Double) bias.get(r);
            }
            act[k] = "tanh".equals(Json.str(layer, "act", "none"));
            inputs = rows.size();
        }
        if (inputs != 2) throw new IOException("the policy has " + inputs + " outputs, not 2 (steer, pedal)");
        return new PolicyBot(w, b, act, name, port);
    }

    /** Starts driving on its own thread (it connects, races, and ends when the game closes the connection). */
    public PolicyBot start() {
        Thread t = new Thread(this, "policy-bot");
        t.setDaemon(true);
        t.start();
        return this;
    }

    public void stop() {
        stopped = true;
        Socket s = socket;
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
                // closing anyway
            }
        }
    }

    /** Why it stopped, or null. */
    public String error() { return error; }

    @Override
    public void run() {
        long deadline = System.currentTimeMillis() + 15_000;
        while (!stopped) {
            try (Socket s = new Socket(InetAddress.getLoopbackAddress(), port)) {
                socket = s;
                s.setTcpNoDelay(true);
                drive(s);
                return;
            } catch (IOException e) {
                if (stopped) return;
                if (System.currentTimeMillis() > deadline) {
                    error = "no game on port " + port;
                    return;
                }
                try {
                    Thread.sleep(300);
                } catch (InterruptedException ie) {
                    return;
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void drive(Socket s) throws IOException {
        OutputStream out = s.getOutputStream();
        send(out, new Json.Out().obj().str("type", "hello").num("protocol", BotServer.PROTOCOL).str("name", name)
                .str("color1", "#8e24aa").str("color2", "#ffffff").endObj().toString());
        BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
        String line;
        while (!stopped && (line = in.readLine()) != null) {
            if (line.isBlank()) continue;
            Object v = Json.parse(line);
            if (!(v instanceof Map<?, ?> m)) continue;
            String type = Json.str(m, "type", "");
            if (type.equals("bye")) return;
            if (!type.equals("state")) continue;
            Map<String, Object> st = (Map<String, Object>) m;
            long tick = (long) Json.num(st, "tick", 0);
            double steer = 0, throttle = 0, brake = 1;
            Map<String, Object> race = (Map<String, Object>) st.get("race");
            if (race == null || !"lights".equals(Json.str(race, "phase", ""))) {
                double[] a = act(observe(st));
                steer = a[0];
                throttle = Math.max(a[1], 0);
                brake = Math.max(-a[1], 0);
            }
            // full precision (Json.Out keeps 6 digits), as the Python SDK sends it
            send(out, "{\"type\":\"control\",\"tick\":" + tick + ",\"steer\":" + steer + ",\"throttle\":" + throttle
                    + ",\"brake\":" + brake + ",\"shift\":0}");
        }
    }

    private static void send(OutputStream out, String line) throws IOException {
        out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    /** racingsim_env.observe: the state message as OBS_SIZE numbers, each clamped to -5..5. */
    @SuppressWarnings("unchecked")
    public static double[] observe(Map<String, Object> st) {
        double[] o = new double[OBS_SIZE];
        int i = 0;
        Map<String, Object> c = (Map<String, Object>) st.get("car");
        double redline = Json.num(c, "redline", 0);
        if (redline == 0) redline = 12000;
        o[i++] = n(c, "speed") / 100;
        o[i++] = n(c, "vLat") / 10;
        o[i++] = n(c, "yawRate");
        o[i++] = n(c, "headingErr");
        o[i++] = n(c, "d") / 10;
        o[i++] = n(c, "dRate") / 10;
        o[i++] = n(c, "gLat") / 5;
        o[i++] = n(c, "gLon") / 5;
        o[i++] = n(c, "slipFront");
        o[i++] = n(c, "slipRear");
        o[i++] = n(c, "wheelsOnTrack") / 4;
        o[i++] = n(c, "draft");
        o[i++] = n(c, "rpm") / redline;
        o[i++] = n(c, "gear") / 8;
        for (Object a : (List<Object>) st.get("ahead")) {
            List<Object> row = (List<Object>) a;
            o[i++] = (Double) row.get(1) * 100;
            o[i++] = (Double) row.get(2) / 20;
            o[i++] = (Double) row.get(3) / 20;
        }
        for (Object r : (List<Object>) st.get("rays")) o[i++] = (Double) r / 200;
        List<Object> opp = (List<Object>) st.get("opponents");
        for (int k = 0; k < 8; k++) {
            if (k < opp.size()) {
                Map<String, Object> p = (Map<String, Object>) opp.get(k);
                o[i++] = n(p, "ds") / 200;
                o[i++] = n(p, "dd") / 10;
                o[i++] = n(p, "relSpeed") / 20;
                o[i++] = 1.0;
            } else {
                i += 4;
            }
        }
        for (int k = 0; k < o.length; k++) o[k] = Math.max(-5.0, Math.min(5.0, o[k]));
        return o;
    }

    private static double n(Map<String, Object> m, String key) {
        return Json.num(m, key, 0);
    }

    /** The forward pass: [steer, pedal], each -1..1. */
    public double[] act(double[] x) {
        for (int k = 0; k < weights.length; k++) {
            double[] y = new double[weights[k].length];
            for (int r = 0; r < y.length; r++) {
                double s = 0;
                double[] w = weights[k][r];
                for (int c = 0; c < w.length; c++) s += w[c] * x[c];
                s += biases[k][r];
                y[r] = tanh[k] ? Math.tanh(s) : s;
            }
            x = y;
        }
        for (int k = 0; k < x.length; k++) x[k] = Math.max(-1.0, Math.min(1.0, x[k]));
        return x;
    }

    public static void main(String[] args) throws Exception {
        String file = null, name = "Neural";
        int port = BotServer.configuredPort() > 0 ? BotServer.configuredPort() : BotServer.DEFAULT_PORT;
        for (int k = 0; k < args.length; k++) {
            if (args[k].equals("--port") && k + 1 < args.length) port = Integer.parseInt(args[++k]);
            else if (args[k].equals("--name") && k + 1 < args.length) name = args[++k];
            else file = args[k];
        }
        if (file == null) {
            System.err.println("usage: PolicyBot policy.json [--port 4510] [--name Neural]");
            System.exit(2);
        }
        PolicyBot bot = load(Path.of(file), name, port);
        bot.run();
        if (bot.error() != null) System.err.println(bot.error());
    }
}
