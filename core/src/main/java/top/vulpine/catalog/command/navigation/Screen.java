package top.vulpine.catalog.command.navigation;

import top.vulpine.catalog.command.argument.ChosenServers;
import top.vulpine.catalog.command.argument.ListFilter;

import java.util.EnumSet;
import java.util.Set;
import java.util.StringJoiner;

/**
 * A screen a button can be pressed on and reopened from.
 */
public sealed interface Screen {

    /**
     * @return what a button carries to say it was pressed here
     */
    String token();

    /**
     * @return the command that opens this screen
     */
    String reopen();

    /**
     * Hands this screen to the visitor method for its kind.
     */
    void accept(Visitor visitor);

    /**
     * Something done differently for each screen.
     */
    interface Visitor {

        void list(ListScreen screen);

        void trash(TrashScreen screen);

        void info(InfoScreen screen);

        void settings(SettingsScreen screen);

        void servers(ServersScreen screen);

        void change(ChangeScreen screen);

    }

    /**
     * @param token a token from {@link #token}
     * @return the screen it names, or null when it names none
     */
    static Screen parse(String token) {

        if (token == null) {
            return null;
        }

        if (token.split("[@:]", 2)[0].equals(ListScreen.NAME)) {
            return ListScreen.parse(token);
        }

        if (token.equals(TrashScreen.NAME)) {
            return new TrashScreen();
        }

        if (token.startsWith(InfoScreen.PREFIX)) {
            return InfoScreen.parse(token);
        }

        if (token.startsWith(SettingsScreen.PREFIX)) {
            return new SettingsScreen(token.substring(SettingsScreen.PREFIX.length()));
        }

        if (token.startsWith(ServersScreen.PREFIX)) {
            return new ServersScreen(token.substring(ServersScreen.PREFIX.length()));
        }

        if (token.startsWith(ChangeScreen.PREFIX)) {
            return ChangeScreen.parse(token);
        }

        return null;
    }

    /**
     * The plugin list with its filters.
     *
     * @param server the server or servers it is about, or null for the one the next screen shows
     */
    record ListScreen(Set<ListFilter> filters, String server) implements Screen {

        private static final String NAME = "list";

        /** Stands between two servers. A token holds no spaces. */
        private static final String BETWEEN = "+";

        public ListScreen(Set<ListFilter> filters) {
            this(filters, null);
        }

        @Override
        public String token() {

            String name = NAME + (server == null ? "" : "@" + server.replace(ChosenServers.BETWEEN, BETWEEN));

            if (filters.isEmpty()) {
                return name;
            }

            StringJoiner joined = new StringJoiner(",", name + ":", "");

            for (ListFilter filter : filters) {
                joined.add(filter.label());
            }

            return joined.toString();
        }

        @Override
        public String reopen() {
            return "/catalog " + (server == null ? "" : "on " + server + " ") + "list" + ListFilter.switches(filters);
        }

        @Override
        public void accept(Visitor visitor) {
            visitor.list(this);
        }

        private static ListScreen parse(String token) {

            Set<ListFilter> filters = EnumSet.noneOf(ListFilter.class);

            int colon = token.indexOf(':');
            String name = colon < 0 ? token : token.substring(0, colon);
            int at = name.indexOf('@');

            if (colon >= 0) {
                for (String label : token.substring(colon + 1).split(",")) {
                    for (ListFilter filter : ListFilter.values()) {
                        if (filter.label().equals(label)) {
                            filters.add(filter);
                        }
                    }
                }
            }

            return new ListScreen(filters, at < 0 ? null
                    : name.substring(at + 1).replace(BETWEEN, ChosenServers.BETWEEN));
        }

    }

    /**
     * What has been removed.
     */
    record TrashScreen() implements Screen {

        private static final String NAME = "trash";

        @Override
        public String token() {
            return NAME;
        }

        @Override
        public String reopen() {
            return "/catalog trash";
        }

        @Override
        public void accept(Visitor visitor) {
            visitor.trash(this);
        }

    }

    /**
     * One project's page.
     *
     * @param server the server it is about, or null for the one the next screen shows
     */
    record InfoScreen(String slug, String server) implements Screen {

        private static final String PREFIX = "info:";

        public InfoScreen(String slug) {
            this(slug, null);
        }

        @Override
        public String token() {
            return PREFIX + slug + (server == null ? "" : "@" + server);
        }

        @Override
        public String reopen() {
            return "/catalog " + (server == null ? "" : "on " + server + " ") + "info " + slug;
        }

        @Override
        public void accept(Visitor visitor) {
            visitor.info(this);
        }

        private static InfoScreen parse(String token) {

            String about = token.substring(PREFIX.length());
            int at = about.indexOf('@');

            return at < 0 ? new InfoScreen(about)
                    : new InfoScreen(about.substring(0, at), about.substring(at + 1));
        }

    }

    /**
     * One plugin's settings.
     */
    record SettingsScreen(String slug) implements Screen {

        private static final String PREFIX = "settings:";

        @Override
        public String token() {
            return PREFIX + slug;
        }

        @Override
        public String reopen() {
            return "/catalog settings " + slug;
        }

        @Override
        public void accept(Visitor visitor) {
            visitor.settings(this);
        }

    }

    /**
     * Where one plugin is installed across the network.
     */
    record ServersScreen(String slug) implements Screen {

        private static final String PREFIX = "servers:";

        @Override
        public String token() {
            return PREFIX + slug;
        }

        @Override
        public String reopen() {
            return "/catalog servers " + slug;
        }

        @Override
        public void accept(Visitor visitor) {
            visitor.servers(this);
        }

    }

    /**
     * The question asked before an install, update or switch.
     *
     * @param verb      the subcommand that asked: install or update
     * @param versionId the build, or null when none was named
     */
    record ChangeScreen(String verb, String slug, String versionId) implements Screen {

        private static final String PREFIX = "do:";

        @Override
        public String token() {
            return PREFIX + verb + ":" + slug + (versionId == null ? "" : "@" + versionId);
        }

        @Override
        public String reopen() {
            return "/catalog " + verb + " " + slug + (versionId == null ? "" : " " + versionId);
        }

        @Override
        public void accept(Visitor visitor) {
            visitor.change(this);
        }

        private static ChangeScreen parse(String token) {

            String rest = token.substring(PREFIX.length());
            int colon = rest.indexOf(':');

            if (colon < 0) {
                return null;
            }

            String about = rest.substring(colon + 1);
            int at = about.indexOf('@');

            return at < 0 ? new ChangeScreen(rest.substring(0, colon), about, null)
                    : new ChangeScreen(rest.substring(0, colon), about.substring(0, at),
                    about.substring(at + 1));
        }

    }

}
