package org.zkoss.zkpreview;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The launcher's command line: which flags exist, what value each takes, and the {@code --help}
 * text. All three come from the one {@link Option} table, so what is accepted and what is
 * documented cannot drift apart.
 *
 * <p>Strict on purpose. The launcher is called by agents that correct their call from its error
 * output; a mistyped flag that was silently ignored ran with defaults and looked like success.
 * Lenient only where the two real callers (the IntelliJ plugin and the zul-writer skill) or the
 * earlier parser already relied on it: a repeated flag keeps its last value, a value may be empty
 * or start with a dash, and both classpath forms may be given ({@code --classpath-file} wins).
 */
final class CommandLine {

    /** Distinct from the JVM's {@code 1} for an uncaught exception, i.e. any other startup failure. */
    static final int USAGE_ERROR_EXIT_CODE = 2;

    private static final Set<String> HELP_FLAGS = Set.of("--help", "-h");
    private static final String FLAG_PREFIX = "--";
    private static final int MAX_PORT = 65535;

    /** What a flag's value must look like. */
    private enum ValueForm {
        TEXT, PORT, POSITIVE_SECONDS, PROCESS_ID, ON_OFF;

        void check(Option option, String value) {
            switch (this) {
                case TEXT -> { }
                case PORT -> requireThat(isIntegerWithin(value, 0, MAX_PORT), option,
                        "a TCP port number from 0 to " + MAX_PORT, value);
                // Trimmed, as Main.controllerPolicy has always parsed it.
                case POSITIVE_SECONDS -> requireThat(isIntegerWithin(value.trim(), 1, Integer.MAX_VALUE), option,
                        "a positive number of seconds", value);
                case PROCESS_ID -> requireThat(isPositiveLong(value), option,
                        "a process id (a positive number)", value);
                case ON_OFF -> checkIsolation(value);
                default -> throw new AssertionError("unhandled value form " + this);
            }
        }

        private static void requireThat(boolean valid, Option option, String expected, String value) {
            if (!valid) {
                throw new UsageException(option.flag() + " expects " + expected + ", got '" + value + "'");
            }
        }

        private static boolean isIntegerWithin(String value, int min, int max) {
            try {
                int number = Integer.parseInt(value);
                return number >= min && number <= max;
            } catch (NumberFormatException e) {
                return false;
            }
        }

        private static boolean isPositiveLong(String value) {
            try {
                return Long.parseLong(value) > 0;
            } catch (NumberFormatException e) {
                return false;
            }
        }

        /** {@link IsolationMode#parse} stays the one definition of the accepted spellings. */
        private static void checkIsolation(String value) {
            try {
                IsolationMode.parse(value);
            } catch (IllegalArgumentException e) {
                throw new UsageException(e.getMessage());
            }
        }
    }

    /** Every flag the launcher accepts, in the order {@code --help} lists them. */
    enum Option {
        CLASSPATH("classpath", "<entries>", ValueForm.TEXT,
                "ZK jars, compiled-output and resource directories, separated by the platform path\n"
                        + "separator (':' on Unix, ';' on Windows). Required unless --classpath-file is given."),
        CLASSPATH_FILE("classpath-file", "<file>", ValueForm.TEXT,
                "A UTF-8 file with one classpath entry per line; wins over --classpath. Use it when an\n"
                        + "inline classpath would overflow the command-line length limit (Windows)."),
        WEBAPP("webapp", "<dir>", ValueForm.TEXT,
                "Required. The document root: a request for /<path>.zul renders <dir>/<path>.zul."),
        PORT("port", "<n>", ValueForm.PORT,
                "TCP port, always on 127.0.0.1. 0 (the default) picks a free one."),
        ISOLATION("isolation", "on|off", ValueForm.ON_OFF,
                "on (the default): Composers and ViewModels are never loaded; bound values render as\n"
                        + "placeholders. off: run the project's own controllers, which executes project code;\n"
                        + "if they fail or time out, the page is rendered again isolated."),
        CONTROLLER_TIMEOUT("controller-timeout", "<seconds>", ValueForm.POSITIVE_SECONDS,
                "Budget for a whole render with --isolation off (default 10)."),
        PARENT_PID("parent-pid", "<pid>", ValueForm.PROCESS_ID,
                "Exit when the process with this id exits."),
        REPORT_PLUGIN("report-plugin", "<text>", ValueForm.TEXT,
                "Caller name and version, for the error page's \"Report on GitHub\" link (optional)."),
        REPORT_IDE("report-ide", "<text>", ValueForm.TEXT,
                "IDE name and version, for the same link (optional)."),
        REPORT_BUILD("report-build", "<text>", ValueForm.TEXT,
                "Build tool of the previewed project, for the same link (optional)."),
        REPORT_LAYOUT("report-layout", "<text>", ValueForm.TEXT,
                "How the docroot was chosen, for the same link (optional)."),
        REPORT_ZKJARS("report-zkjars", "<text>", ValueForm.TEXT,
                "Summary of the ZK jars on the classpath, for the same link (optional).");

        private final String name;
        private final String valuePlaceholder;
        private final ValueForm form;
        private final String description;

        Option(String name, String valuePlaceholder, ValueForm form, String description) {
            this.name = name;
            this.valuePlaceholder = valuePlaceholder;
            this.form = form;
            this.description = description;
        }

        String flag() {
            return FLAG_PREFIX + name;
        }

        private String synopsis() {
            return flag() + " " + valuePlaceholder;
        }

        private static Optional<Option> byFlag(String arg) {
            return Arrays.stream(values()).filter(option -> option.flag().equals(arg)).findFirst();
        }
    }

    private static final String USAGE_HEAD = ""
            + "Usage: java -jar zk-preview-launcher.jar (--classpath <entries> | --classpath-file <file>)\n"
            + "           --webapp <dir> [options]\n"
            + "\n"
            + "Renders ZUL pages with the ZK jars you pass and serves them over HTTP on 127.0.0.1.\n"
            + "\n"
            + "Options:\n";

    private static final String USAGE_TAIL = ""
            + "  -h, --help\n"
            + "      Print this help to stdout and exit.\n"
            + "\n"
            + "Startup: once the server is bound, the launcher prints the line PREVIEW_PORT=<n> to\n"
            + "stdout. Wait for that line and read the port from it; a logger on the classpath may write\n"
            + "other lines to stdout too. The process then serves until it is killed (SIGTERM is handled).\n"
            + "\n"
            + "Endpoints:\n"
            + "  GET /<path>.zul                  The rendered page (text/html). 500 with an error page\n"
            + "                                   when the render fails; 404 when there is no such page.\n"
            + "  GET /<path>.zul?listeners=json   The page's event listeners as JSON, from the same render.\n"
            + "                                   Schema: zk-preview-launcher/README.md.\n"
            + "  GET /zkau/web/*                  ZK's own JavaScript and CSS.\n"
            + "  POST /zkau                       A stub; the first paint sends no AU request.\n"
            + "  GET /<any other path>            A regular file under --webapp; otherwise 404.\n"
            + "\n"
            + "Exit codes: 0 after --help. 2 for a usage error: this text, then \"error: <reason>\" on\n"
            + "stderr. Any other startup failure prints a stack trace on stderr and usually exits 1.\n"
            + "No error prints the PREVIEW_PORT line.\n";

    private static final String USAGE = USAGE_HEAD + optionsSection() + USAGE_TAIL;

    static String usage() {
        return USAGE;
    }

    /** {@code --help} or {@code -h} anywhere wins over every other argument, valid or not. */
    static boolean asksForHelp(String[] args) {
        return Arrays.stream(args).anyMatch(HELP_FLAGS::contains);
    }

    /**
     * The flag values by name without the leading dashes ({@code "webapp"} -> {@code "/w"}), every
     * one already checked against its {@link ValueForm}.
     *
     * @throws UsageException naming the first thing wrong with {@code args}
     */
    static Map<String, String> parse(String[] args) {
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i < args.length; i += 2) {
            Option option = optionAt(args, i);
            String value = valueOf(option, args, i + 1);
            option.form.check(option, value);
            values.put(option.name, value);
        }
        requirePresent(values);
        return values;
    }

    private static Option optionAt(String[] args, int index) {
        String arg = args[index];
        if (!arg.startsWith(FLAG_PREFIX)) {
            throw new UsageException("unexpected argument '" + arg + "': every value must follow its flag");
        }
        return Option.byFlag(arg).orElseThrow(() -> new UsageException("unknown flag '" + arg + "'"));
    }

    /** A value that is itself one of our flags means the real value was left out. */
    private static String valueOf(Option option, String[] args, int index) {
        if (index >= args.length || Option.byFlag(args[index]).isPresent()) {
            throw new UsageException(option.flag() + " needs a value: " + option.valuePlaceholder);
        }
        return args[index];
    }

    private static void requirePresent(Map<String, String> values) {
        if (!values.containsKey(Option.WEBAPP.name)) {
            throw new UsageException("missing required " + Option.WEBAPP.synopsis());
        }
        if (!values.containsKey(Option.CLASSPATH.name) && !values.containsKey(Option.CLASSPATH_FILE.name)) {
            throw new UsageException("missing required " + Option.CLASSPATH.synopsis()
                    + " or " + Option.CLASSPATH_FILE.synopsis());
        }
    }

    private static String optionsSection() {
        StringBuilder section = new StringBuilder();
        for (Option option : Option.values()) {
            section.append("  ").append(option.synopsis()).append('\n')
                    .append("      ").append(option.description.replace("\n", "\n      ")).append('\n');
        }
        return section.toString();
    }

    private CommandLine() {
    }
}
