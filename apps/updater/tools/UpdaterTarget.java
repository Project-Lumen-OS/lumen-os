// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * UpdaterTarget: writes the updater's src/org/lumen/updater/Target.java (the Target.SPEC of one model, read by the
 * shared module apps/core/lumen-updater, UpdateTarget) from its target spec, a data file (apps/updater/README.md):
 * apps/updater/target.spec for every model whose image names its OTA facts in ro.lumen.ota.* properties, or the
 * model's devices/&lt;code&gt;/apps/updater/target.spec. A recipe runs it with the line
 * {@code gen apps/updater/tools/UpdaterTarget.java SPEC src/org/lumen/updater/Target.java}
 * (tools/devices/assemble_app.py), so the source is made where the app is assembled and is never kept in the tree;
 * the Gradle task updaterTargets runs it for every model (build/gradle/updater-targets).
 *
 *   java apps/updater/tools/UpdaterTarget.java SPEC [--root GSI]
 *
 * One JDK file, no other class: the JDK the APK build needs runs it as it is (java FILE.java), on every build host
 * and in every gate. Output on stdout, UTF-8, LF; exit 0, 1 on a spec error (message on stderr), 2 on usage.
 */
public final class UpdaterTarget {
    private UpdaterTarget() {}

    static final class SpecError extends Exception {
        SpecError(String m) { super(m); }
    }

    /** Spec word -> the Java of its builder call; %s are the arguments in order. */
    static final Map<String, String> CALLS = new LinkedHashMap<>();
    static {
        CALLS.put("props", ".props(\"%s\")");
        CALLS.put("device", ".device(\"%s\")");
        CALLS.put("device_from", ".deviceFrom(\"%s\")");
        CALLS.put("versions", ".versions(VersionScheme.%s)");
        CALLS.put("channels", ".channels(ChannelRule.%s)");
        CALLS.put("default_manifest", ".defaultManifest(%s)");
        CALLS.put("beta", ".beta(\"%s\", %s)");
        CALLS.put("fallback_file", ".fallbackFile(\"%s\")");
        CALLS.put("guide", ".guide(UpdateTarget.PROJECT_URL + \"/blob/main/%s\")");
        CALLS.put("dir", ".dir(OtaDir.%s)");
        CALLS.put("install", ".install(InstallKind.%s)");
        CALLS.put("checks", ".checks(InstallChecks.%s)");
        CALLS.put("checks_from", ".checksFrom(\"%s\", InstallChecks.%s)");
        CALLS.put("dsu_handover", ".dsuHandover(%s)");
        CALLS.put("hide_without_device", ".hideWithoutDevice(%s)");
        CALLS.put("compressed_snapshots", ".compressedSnapshots(%s)");
    }
    /** Words whose values name a constant of the shared module: written lower case in the spec. */
    static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]*");
    static final Pattern TEXT = Pattern.compile("[A-Za-z0-9._/:-]+");
    static final Pattern BOOL = Pattern.compile("true|false");

    public static void main(String[] args) throws IOException {
        String spec = null;
        Path root = null;
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--root") && i + 1 < args.length) {
                root = Paths.get(args[++i]);
            } else if (spec == null && !args[i].startsWith("--")) {
                spec = args[i];
            } else {
                spec = null;
                break;
            }
        }
        if (spec == null) {
            System.err.println("usage: java apps/updater/tools/UpdaterTarget.java SPEC [--root GSI]");
            System.exit(2);
        }
        Path file = Paths.get(spec);
        if (root == null) {
            // the tree that holds the spec: the folder above apps/ or devices/
            root = file.toAbsolutePath().getParent();
            while (root != null && !Files.isDirectory(root.resolve("devices"))) root = root.getParent();
            if (root == null) root = Paths.get(".");
        }
        try {
            byte[] out = render(Files.readAllLines(file, StandardCharsets.UTF_8), spec, root)
                    .getBytes(StandardCharsets.UTF_8);
            System.out.write(out);
            System.out.flush();
        } catch (SpecError e) {
            System.err.println("UpdaterTarget: " + e.getMessage());
            System.exit(1);
        }
    }

    /** Target.java of the spec LINES (named WHERE in errors); ROOT is the tree whose devices/ the spec may read. */
    static String render(List<String> lines, String where, Path root) throws SpecError, IOException {
        List<String> doc = new ArrayList<>();
        List<String> body = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        String channel = null;
        TreeSet<String> seen = new TreeSet<>();
        for (int n = 1; n <= lines.size(); n++) {
            String line = lines.get(n - 1);
            String at = where + ":" + n;
            if (line.isEmpty() || line.startsWith("#")) continue;
            int sp = line.indexOf(' ');
            String word = sp < 0 ? line : line.substring(0, sp);
            String rest = sp < 0 ? "" : line.substring(sp + 1);
            if (word.equals("doc")) {
                if (!body.isEmpty() || channel != null) throw new SpecError(at + ": doc lines come first");
                doc.add(rest);
                continue;
            }
            if (word.equals("note")) {
                if (rest.isEmpty()) throw new SpecError(at + ": an empty note");
                notes.add(rest);
                continue;
            }
            String[] v = rest.trim().isEmpty() ? new String[0] : rest.trim().split(" +");
            if (!seen.add(word)) throw new SpecError(at + ": " + word + " given twice");
            if (word.equals("channel_tag")) {
                if (!body.isEmpty()) throw new SpecError(at + ": channel_tag comes before the builder lines");
                if (!notes.isEmpty()) throw new SpecError(at + ": a note before channel_tag");
                one(at, word, v, TEXT);
                channel = v[0];
                continue;
            }
            String call = CALLS.get(word);
            if (call == null) throw new SpecError(at + ": unknown word " + word);
            String code;
            switch (word) {
                case "versions": case "channels": case "dir": case "install": case "checks":
                    code = String.format(call, one(at, word, v, NAME).toUpperCase(Locale.ROOT));
                    break;
                case "checks_from":
                    if (v.length != 2 || !TEXT.matcher(v[0]).matches() || !NAME.matcher(v[1]).matches()) {
                        throw new SpecError(at + ": checks_from PROPERTY default_checks");
                    }
                    code = String.format(call, v[0], v[1].toUpperCase(Locale.ROOT));
                    break;
                case "dsu_handover": case "hide_without_device":
                    code = String.format(call, one(at, word, v, BOOL));
                    break;
                case "default_manifest":
                    code = String.format(call, download(channel, one(at, word, v, TEXT)));
                    break;
                case "beta":
                    if (v.length != 2 || !TEXT.matcher(v[0]).matches() || !TEXT.matcher(v[1]).matches()) {
                        throw new SpecError(at + ": beta STABLE_FILE BETA_FILE");
                    }
                    code = String.format(call, v[0], download(channel, v[1]));
                    break;
                case "compressed_snapshots":
                    if (!one(at, word, v, TEXT).equals("ota.conf")) {
                        throw new SpecError(at + ": compressed_snapshots takes ota.conf (the models' vabc=yes)");
                    }
                    code = String.format(call, quoted(vabc(root)));
                    break;
                default:
                    code = String.format(call, one(at, word, v, TEXT));
            }
            for (String note : notes) body.add("            // " + note);
            notes.clear();
            body.add("            " + code);
        }
        if (!notes.isEmpty()) throw new SpecError(where + ": a note after the last builder line");
        if (body.isEmpty()) throw new SpecError(where + ": no builder line");
        if (doc.isEmpty()) throw new SpecError(where + ": no doc line");
        StringBuilder s = new StringBuilder();
        s.append("// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0\n");
        s.append("package org.lumen.updater;\n\n/**\n");
        for (String d : doc) s.append(d.isEmpty() ? " *\n" : " * " + escape(d) + "\n");
        s.append(" */\nfinal class Target {\n    private Target() {}\n\n");
        if (channel != null) {
            s.append("    static final String CHANNEL = UpdateTarget.DOWNLOADS + \"").append(channel).append("/\";\n\n");
        }
        s.append("    static final UpdateTarget SPEC = new UpdateTarget.Builder()\n");
        for (String b : body) s.append(b).append('\n');
        s.append("            .build();\n}\n");
        return s.toString();
    }

    static String one(String at, String word, String[] v, Pattern p) throws SpecError {
        if (v.length != 1 || !p.matcher(v[0]).matches()) {
            throw new SpecError(at + ": " + word + " takes one value matching " + p.pattern());
        }
        return v[0];
    }

    /** A release file: relative to the channel tag when the spec names one, else to the downloads address. */
    static String download(String channel, String file) {
        return channel != null ? "CHANNEL + \"" + file + "\"" : "UpdateTarget.DOWNLOADS + \"" + file + "\"";
    }

    static String quoted(TreeSet<String> ids) {
        StringBuilder s = new StringBuilder();
        for (String id : ids) s.append(s.length() == 0 ? "" : ", ").append('"').append(id).append('"');
        return s.toString();
    }

    static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** A descriptor's own key=value text through tools/devices/layered.py, the one reader (its file, else its table in
     *  the folder's TOML file devices/&lt;model&gt;/model.toml); null when the model has none. */
    static String descriptor(Path root, Path conf) throws IOException {
        Process p = new ProcessBuilder("python3", "-B", root.resolve("tools/devices/layered.py").toString(), "--text",
                conf.toString()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        String text = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try {
            return p.waitFor() == 0 ? text : null;
        } catch (InterruptedException e) {
            throw new IOException(e);
        }
    }

    /** The wire_id of every devices/&lt;model&gt;/ota.conf that says vabc=yes (the vendor's compressed snapshots). */
    static TreeSet<String> vabc(Path root) throws IOException, SpecError {
        TreeSet<String> ids = new TreeSet<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(root.resolve("devices"))) {
            for (Path d : ds) {
                Path conf = d.resolve("ota.conf");
                String text = descriptor(root, conf);
                if (text == null) continue;
                String id = null, on = null;
                for (String l : text.split("\n")) {
                    if (l.startsWith("wire_id=")) id = l.substring(8).trim();
                    if (l.startsWith("vabc=")) on = l.substring(5).trim();
                }
                if (id == null || on == null) throw new SpecError(root.relativize(conf) + ": no wire_id or vabc line");
                if (on.equals("yes")) ids.add(id);
            }
        }
        if (ids.isEmpty()) throw new SpecError("compressed_snapshots ota.conf: no devices/*/ota.conf says vabc=yes");
        return ids;
    }
}
