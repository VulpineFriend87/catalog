package top.vulpine.catalog.command.argument;

import net.kyori.adventure.text.Component;
import org.jetbrains.annotations.NotNull;
import revxrsal.commands.Lamp;
import revxrsal.commands.LampBuilderVisitor;
import revxrsal.commands.command.CommandActor;
import revxrsal.commands.command.CommandParameter;
import revxrsal.commands.command.ExecutableCommand;
import revxrsal.commands.exception.SendableException;
import revxrsal.commands.node.ExecutionContext;
import revxrsal.commands.node.ParameterNamingStrategy;
import revxrsal.commands.parameter.ParameterType;
import revxrsal.commands.process.CommandCondition;
import revxrsal.commands.process.SenderResolver;
import revxrsal.commands.stream.MutableStringStream;
import top.vulpine.catalog.Catalog;
import top.vulpine.catalog.command.permission.PathPermission;
import top.vulpine.catalog.command.permission.RequiresPermission;
import top.vulpine.catalog.command.screen.Outcomes;
import top.vulpine.catalog.command.service.Chat;
import top.vulpine.catalog.platform.Viewer;

import java.util.function.Function;

/**
 * Hands commands their {@link Viewer} or {@link Caller}.
 *
 * <p>Lamp reads a {@link Caller} from the input where the path has {@code <server>}. In any other
 * path it is the sender.</p>
 *
 * <p>Also checks the {@link RequiresPermission} of each command.</p>
 */
public final class Callers<A extends CommandActor>
        implements LampBuilderVisitor<A>, SenderResolver<A>, ParameterType<A, Caller>,
        CommandCondition<A> {

    private final Function<A, Viewer> viewers;

    /**
     * @param viewers the viewer of a platform's command sender
     */
    public Callers(Function<A, Viewer> viewers) {
        this.viewers = viewers;
    }

    @Override
    public void visit(@NotNull Lamp.Builder<A> builder) {

        ParameterNamingStrategy others = ParameterNamingStrategy.lowerCaseWithSpace();

        builder.senderResolver(this)
                .commandCondition(this)
                .parameterNamingStrategy(parameter -> parameter.getType() == Caller.class
                        ? "server" : others.getName(parameter))
                .suggestionProviders(providers -> providers.addProvider(Caller.class,
                        context -> Suggestions.servers(context.lamp().dependency(Catalog.class),
                                viewers.apply(context.actor()), context.input())))
                .permissionFactory((annotations, lamp) -> {
                    RequiresPermission permission = annotations.get(RequiresPermission.class);
                    return permission == null ? null : new PathPermission<>(permission.value(), viewers, lamp);
                })
                .hooks(hooks -> hooks.onCommandRegistered((command, cancel) -> PathPermission.registered(command)))
                .parameterTypes(types -> types.addParameterType(Caller.class, this))
                .dispatcherSettings(settings -> settings.rejectTrailingInput(true));
    }

    @Override
    public boolean isSenderType(@NotNull CommandParameter parameter) {
        return parameter.type() == Viewer.class || parameter.type() == Caller.class;
    }

    @Override
    public @NotNull Object getSender(@NotNull Class<?> type, @NotNull A actor,
                                     @NotNull ExecutableCommand<A> command) {
        Viewer viewer = viewers.apply(actor);
        return type == Caller.class ? new Caller(viewer, null) : viewer;
    }

    @Override
    public Caller parse(@NotNull MutableStringStream input, @NotNull ExecutionContext<A> context) {
        return new Caller(viewers.apply(context.actor()),
                context.lamp().dependency(Catalog.class).elsewhere(input.readString()));
    }

    /**
     * Refuses a server the command cannot run on.
     *
     * <p>Lamp calls it once it has chosen the command. An error while the name is read can lose to
     * the error of another command.</p>
     */
    @Override
    public void test(@NotNull ExecutionContext<A> context) {

        Caller caller = context.getResolvedArgumentOrNull(Caller.class);

        // Without <server> the path's own permission was enough.
        if (caller == null) {
            return;
        }

        Catalog catalog = context.lamp().dependency(Catalog.class);
        String server = caller.server();

        if (catalog.getServerName() == null) {
            throw new Refused(caller.viewer(), Outcomes.networkOff());
        }

        if (!PathPermission.allowsOn(context.command(), context.actor(), server)) {
            throw new Refused(caller.viewer(),
                    Outcomes.notAllowedOn(server == null ? catalog.getServerName() : server));
        }

        if (server != null && !catalog.knownServers().contains(server)) {
            throw new Refused(caller.viewer(), Outcomes.unknownServer(server));
        }
    }

    /**
     * A server the command cannot be about.
     */
    private static final class Refused extends SendableException {

        private final transient Viewer viewer;

        private final transient Component reason;

        private Refused(Viewer viewer, Component reason) {
            this.viewer = viewer;
            this.reason = reason;
        }

        @Override
        public void sendTo(@NotNull CommandActor actor) {
            Chat.send(viewer, reason);
        }

    }

}
