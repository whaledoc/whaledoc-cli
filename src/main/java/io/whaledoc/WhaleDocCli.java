package io.whaledoc;

import io.whaledoc.commands.auth.LoginCommand;
import io.whaledoc.commands.auth.LogoutCommand;
import io.whaledoc.commands.auth.StatusCommand;
import io.whaledoc.commands.update.UpdateCommand;
import io.whaledoc.commands.webhook.ListenCommand;
import io.whaledoc.commands.webhook.TriggerCommand;
import io.whaledoc.commands.workspace.WorkspaceCommand;
import io.whaledoc.config.AppDirectories;
import io.whaledoc.update.UpdateService;
import io.whaledoc.utility.VersionProvider;
import picocli.CommandLine;
import picocli.CommandLine.Model.CommandSpec;

import static picocli.CommandLine.*;

@Command(
        name = "whaledoc",
        subcommands = {
                LoginCommand.class,
                LogoutCommand.class,
                StatusCommand.class,
                ListenCommand.class,
                TriggerCommand.class,
                WorkspaceCommand.class,
                UpdateCommand.class,
                HelpCommand.class
        },
        mixinStandardHelpOptions = true,
        header = {
                "The official command-line tool for WhaleDoc."
        },
        headerHeading = "%n",
        customSynopsis = {
                "whaledoc [command]"
        },
        synopsisHeading = "%nUsage:%n  ",
        optionListHeading = "%nFlags:%n",
        commandListHeading = "%nCommands:%n",
        footer = "%nUse \"whaledoc [command] --help\" for more information about a command.",
        versionProvider = VersionProvider.class
)
public class WhaleDocCli implements Runnable {

    private static final String LOG_DIRECTORY_PROPERTY = "whaledoc.log.dir";

    @Spec
    CommandSpec spec;

    @Option(
            names = {"-h", "--help"},
            usageHelp = true,
            description = "Help about any command."
    )
    boolean help;

    @Option(
            names = {"-v", "--version"},
            versionHelp = true,
            description = "Get the version of the WhaleDoc CLI"
    )
    boolean version;

    public static void main(String... args) {

        // Must run before anything logs: logback.xml reads the log directory when logging starts
        System.setProperty(LOG_DIRECTORY_PROPERTY, AppDirectories.forCurrentUser().logs().toString());

        UpdateService.cleanUpPreviousVersion();

        ApplicationContext context = ApplicationContext.create();
        CommandLine commandLine = new CommandLine(new WhaleDocCli(), new CommandFactory(context));

        commandLine.setColorScheme(context.console().helpColorScheme());

        int exitCode = commandLine.execute(args);
        System.exit(exitCode);
    }

    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }
}