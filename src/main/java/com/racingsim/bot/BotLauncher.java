package com.racingsim.bot;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * A bot chosen from a file in the race menu: the game starts it and it connects to the game's bot
 * server like any other bot.
 * <ul>
 *   <li>{@code .py}: run with Python ({@code python}, else the {@code py} launcher);</li>
 *   <li>{@code .json}: a trained policy (tools/train), run inside the game by {@link PolicyBot};</li>
 *   <li>{@code .exe}, {@code .bat} / {@code .cmd}, {@code .jar}: run as they are ({@code .jar} with {@code java -jar}).</li>
 * </ul>
 * Each gets {@code --port <port>} and {@code RACINGSIM_BOTS=<port>}; a program's output goes to
 * {@code racingsim-bot.log} in the temp folder.
 */
public final class BotLauncher {

    public static final String[] EXTENSIONS = {"py", "json", "exe", "bat", "cmd", "jar"};

    private Path file;
    private Process process;
    private PolicyBot policy;
    private int idBefore;
    private String error;
    private final Path log = Path.of(System.getProperty("java.io.tmpdir"), "racingsim-bot.log");

    public static boolean supported(Path p) {
        return List.of(EXTENSIONS).contains(extension(p));
    }

    private static String extension(Path p) {
        String n = p.getFileName().toString();
        int dot = n.lastIndexOf('.');
        return dot < 0 ? "" : n.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** The chosen file, or null. */
    public Path file() { return file; }

    /** True for a trained policy run inside the game (it can drive in lockstep: it answers at once). */
    public boolean inProcess() { return policy != null; }

    /** Starts the bot in {@code f}; it connects to {@code server}. Stops the previous one first. */
    public void launch(Path f, BotServer server) throws IOException {
        stop();
        file = f;
        error = null;
        idBefore = server.lastId();
        int port = server.port();
        String ext = extension(f);
        if (ext.equals("json")) {
            policy = PolicyBot.load(f, "Neural", port).start();
            return;
        }
        List<String> cmd = new ArrayList<>();
        switch (ext) {
            case "py" -> cmd.add(findPython());
            case "jar" -> {
                cmd.add(javaExecutable());
                cmd.add("-jar");
            }
            case "bat", "cmd" -> {
                cmd.add("cmd.exe");
                cmd.add("/c");
            }
            case "exe" -> { }
            default -> throw new IOException("not a bot file: " + f.getFileName());
        }
        cmd.add(f.toAbsolutePath().toString());
        cmd.add("--port");
        cmd.add(Integer.toString(port));
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(f.toAbsolutePath().getParent().toFile())
                .redirectErrorStream(true).redirectOutput(log.toFile());
        pb.environment().put("RACINGSIM_BOTS", Integer.toString(port));
        pb.environment().put("PYTHONUNBUFFERED", "1");
        process = pb.start();
        System.out.println("Bot file " + f + ": " + String.join(" ", cmd) + " (output: " + log + ")");
    }

    /** The bot's connection once it has said hello (the first new one since it was started), or null. */
    public BotConnection connection(BotServer server) {
        if (file == null || server == null) return null;
        for (BotConnection c : server.ready()) if (c.id() > idBefore) return c;
        return null;
    }

    /** A short status line for the menu. */
    public String status(BotServer server) {
        if (file == null) return "";
        BotConnection c = connection(server);
        if (c != null) return "connected as " + c.name();
        if (error != null) return error;
        if (policy != null && policy.error() != null) return policy.error();
        if (process != null && !process.isAlive()) return "stopped (exit code " + process.exitValue() + "): see " + log;
        return "starting...";
    }

    /** Stops the bot (and anything it started). */
    public void stop() {
        if (policy != null) policy.stop();
        policy = null;
        if (process != null) {
            process.descendants().forEach(ProcessHandle::destroy);
            process.destroy();
        }
        process = null;
        file = null;
    }

    private static String findPython() {
        for (String exe : new String[]{"python", "py"}) {
            try {
                Process p = new ProcessBuilder(exe, "--version").redirectErrorStream(true).start();
                p.getInputStream().readAllBytes();
                if (p.waitFor() == 0) return exe;
            } catch (IOException e) {
                // try the next one
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return "python";
    }

    private static String javaExecutable() {
        Path j = Path.of(System.getProperty("java.home", ""), "bin", "java.exe");
        return Files.isRegularFile(j) ? j.toString() : "java";
    }

    /**
     * Opens the Windows file browser (on top of the game) and completes with the chosen file, or
     * null if it was cancelled. Runs on its own thread: the game keeps drawing meanwhile.
     */
    public static CompletableFuture<Path> browse(Path initialDir) {
        return CompletableFuture.supplyAsync(() -> {
            String dir = initialDir != null && Files.isDirectory(initialDir) ? initialDir.toAbsolutePath().toString() : "";
            String script = String.join("\n",
                    "Add-Type -AssemblyName System.Windows.Forms",
                    "[Console]::OutputEncoding = [System.Text.Encoding]::UTF8",
                    "$owner = New-Object System.Windows.Forms.Form -Property @{TopMost = $true; ShowInTaskbar = $false}",
                    "$d = New-Object System.Windows.Forms.OpenFileDialog",
                    "$d.Title = 'Choose a bot to race'",
                    "$d.Filter = 'Bots (*.py;*.json;*.exe;*.bat;*.cmd;*.jar)|*.py;*.json;*.exe;*.bat;*.cmd;*.jar|All files (*.*)|*.*'",
                    "$d.InitialDirectory = '" + dir.replace("'", "''") + "'",
                    "if ($d.ShowDialog($owner) -eq [System.Windows.Forms.DialogResult]::OK) { [Console]::Out.Write($d.FileName) }");
            String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
            try {
                Process p = new ProcessBuilder("powershell.exe", "-NoProfile", "-STA", "-NonInteractive", "-WindowStyle", "Hidden",
                        "-EncodedCommand", encoded).redirectError(ProcessBuilder.Redirect.DISCARD).start();
                String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
                p.waitFor();
                return out.isEmpty() ? null : Path.of(out);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        });
    }

    /** A remembered folder for the next browse (the chosen file's), or the bots folder next to the game. */
    public static Path startFolder(Path last) {
        if (last != null && last.getParent() != null) return last.getParent();
        for (String c : new String[]{"bots", "tools/train/runs", "."}) {
            File f = new File(c);
            if (f.isDirectory()) return f.toPath();
        }
        return null;
    }
}
