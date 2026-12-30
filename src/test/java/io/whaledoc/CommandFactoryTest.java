package io.whaledoc;

import io.whaledoc.auth.AuthClient;
import io.whaledoc.config.ApplicationConfig;
import io.whaledoc.config.ConfigManager;
import io.whaledoc.console.TestConsole;
import io.whaledoc.update.UpdateService;
import io.whaledoc.webhook.WebhookClient;
import io.whaledoc.workspace.WorkspaceClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import picocli.CommandLine;

import java.io.PrintWriter;
import java.io.StringWriter;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(MockitoExtension.class)
class CommandFactoryTest {

    @Mock
    private ConfigManager configManager;

    @Mock
    private AuthClient authClient;

    @Mock
    private WebhookClient webhookClient;

    @Mock
    private WorkspaceClient workspaceClient;

    @Mock
    private UpdateService updateService;

    @Test
    void shouldPrintConfiguredVersionWhenVersionIsRequested() {

        // given
        StringWriter output = new StringWriter();
        CommandLine commandLine = createCommandLine(output);

        // when
        int exitCode = commandLine.execute("--version");

        // then
        assertThat(exitCode).isZero();
        assertThat(output.toString()).isEqualToIgnoringNewLines("WhaleDoc version 1.2.3");
    }

    @Test
    void shouldCreateEverySubcommandWhenCommandLineIsBuilt() {

        // given
        StringWriter output = new StringWriter();

        // when
        CommandLine commandLine = createCommandLine(output);

        // then
        assertThat(commandLine.getSubcommands()).containsOnlyKeys("login", "logout", "status", "listen", "trigger", "workspace", "update", "help");
    }

    @ParameterizedTest
    @ValueSource(strings = {"listen", "trigger", "workspace"})
    void shouldPrintDescriptionOnceWhenCommandHelpIsRequested(String command) {

        // given
        StringWriter output = new StringWriter();
        CommandLine commandLine = createCommandLine(output);
        String description = commandLine.getSubcommands().get(command).getCommandSpec().usageMessage().header()[0];

        // when
        commandLine.execute(command, "--help");

        // then
        assertThat(output.toString()).containsOnlyOnce(description);
    }

    @Test
    void shouldListEveryCommandWithItsDescriptionWhenHelpIsRequested() {

        // given
        StringWriter output = new StringWriter();
        CommandLine commandLine = createCommandLine(output);

        // when
        int exitCode = commandLine.execute("help");

        // then
        assertThat(exitCode).isZero();
        assertThat(output.toString())
                .contains("Listen for webhook events.")
                .contains("Send a test webhook event.")
                .contains("List and switch the workspaces the CLI works in.");
    }

    @Test
    void shouldPrintCommandHelpWhenHelpIsRequestedForCommand() {

        // given
        StringWriter output = new StringWriter();
        CommandLine commandLine = createCommandLine(output);

        // when
        int exitCode = commandLine.execute("help", "listen");

        // then
        assertThat(exitCode).isZero();
        assertThat(output.toString()).contains("whaledoc listen [flags]");
    }

    private CommandLine createCommandLine(StringWriter output) {

        ApplicationContext context = new ApplicationContext(
                new ApplicationConfig("https://api.example.com", "https://app.example.com", "https://releases.example.com", "1.2.3"),
                TestConsole.plain().console(),
                configManager,
                authClient,
                webhookClient,
                workspaceClient,
                updateService
        );

        CommandLine commandLine = new CommandLine(new WhaleDocCli(), new CommandFactory(context));
        commandLine.setOut(new PrintWriter(output));

        return commandLine;
    }
}
