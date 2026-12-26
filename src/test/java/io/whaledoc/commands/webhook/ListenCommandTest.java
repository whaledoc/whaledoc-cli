package io.whaledoc.commands.webhook;

import io.whaledoc.config.ConfigManager;
import io.whaledoc.config.WhaleDocConfig;
import io.whaledoc.console.TestConsole;
import io.whaledoc.exceptions.ApiException;
import io.whaledoc.http.Reconnect;
import io.whaledoc.http.WebSocketConnection;
import io.whaledoc.webhook.ForwardResult;
import io.whaledoc.webhook.ListenListener;
import io.whaledoc.webhook.ListenMessage;
import io.whaledoc.webhook.SignedEvent;
import io.whaledoc.webhook.WebhookClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import picocli.CommandLine;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;

@ExtendWith(MockitoExtension.class)
class ListenCommandTest {

    private static final String ACCESS_TOKEN = "access-token";
    private static final String FORWARD_URL = "http://localhost:8080/events";
    private static final String APP_URL = "https://app.example.com";
    private static final String PRETTY_JSON = "{\n  \"id\" : \"evt_1\"\n}";
    private static final String SECRET = "whsec_MfKQ9r8GKYqrTwjUPD8ILPZIo2LaLaSw";
    private static final ListenMessage MESSAGE = new ListenMessage("event", "job.completed", "evt_1",
            "{\"type\":\"event\",\"headers\":{},\"body\":\"{}\"}");
    private static final SignedEvent EVENT = new SignedEvent("evt_1", "job.completed",
            Map.of("webhook-id", "evt_1"), "{\"id\":\"evt_1\"}");
    private static final ListenMessage READY = new ListenMessage("ready", null, null,
            "{\"type\":\"ready\",\"signingSecret\":\"" + SECRET + "\"}");
    private static final ListenMessage DISCONNECTED = new ListenMessage("disconnected", null, null,
            "{\"type\":\"disconnected\",\"by\":\"Jane Doe\"}");
    private static final String ANSWER = "{\"type\":\"answer\",\"eventId\":\"evt_1\"}";

    @Mock
    private ConfigManager configManager;

    @Mock
    private WebhookClient webhookClient;

    @Mock
    private WebSocketConnection connection;

    @Captor
    private ArgumentCaptor<ListenListener> listenerCaptor;

    private final TestConsole testConsole = TestConsole.plain();

    private CommandLine commandLine;

    @BeforeEach
    void setUp() {

        commandLine = new CommandLine(new ListenCommand(configManager, webhookClient, testConsole.console(), APP_URL));
    }

    @Test
    void shouldReturnErrorWithoutListeningWhenUserIsNotLoggedIn() {

        // given
        given(configManager.load()).willReturn(createConfig(null));

        // when
        int exitCode = commandLine.execute();

        // then
        assertThat(exitCode).isEqualTo(1);
        assertThat(testConsole.errors()).isEqualToIgnoringNewLines("x You're not logged in. Run whaledoc login first.");
        then(webhookClient).shouldHaveNoInteractions();
    }

    @Test
    void shouldReturnErrorWhenConnectionIsRejected() throws InterruptedException {

        // given
        givenUserIsLoggedInAndListening();
        willThrow(new ApiException(401, "Unauthorized")).given(connection).awaitCompletion();

        // when
        int exitCode = commandLine.execute();

        // then
        assertThat(exitCode).isEqualTo(1);
    }

    @Test
    void shouldListenForAllEventsWithoutForwardUrlWhenNoneAreGiven() {

        // given
        givenUserIsLoggedInAndListening();

        // when
        int exitCode = commandLine.execute();

        // then
        assertThat(exitCode).isZero();
        then(webhookClient).should().listen(eq(ACCESS_TOKEN), eq(Set.of("*")), any());
    }

    @Test
    void shouldListenForRequestedEventsWhenEventsAreGiven() {

        // given
        givenUserIsLoggedInAndListening();

        // when
        int exitCode = commandLine.execute("--events", "job.completed,document.created");

        // then
        assertThat(exitCode).isZero();
        then(webhookClient).should().listen(eq(ACCESS_TOKEN), eq(Set.of("job.completed", "document.created")), any());
    }

    @Test
    void shouldSendParsedForwardUrlWhenForwardUrlHasNoScheme() {

        // given
        givenUserIsLoggedInAndForwarding();

        // when
        commandLine.execute("--forward-to", "localhost:8080/events");

        // then
        then(webhookClient).should().listen(eq(ACCESS_TOKEN), eq(URI.create(FORWARD_URL)), anySet(), any());
    }

    @Test
    void shouldPrintSigningSecretRightBelowReadyAndBlankLineAfterItWhenForwarding() {

        // given
        ListenListener listener = givenListeningWithForwardUrl(FORWARD_URL);
        given(webhookClient.field(READY, "signingSecret")).willReturn(Optional.of(SECRET));

        // when
        listener.onMessage(READY);

        // then
        assertThat(testConsole.output().lines()).containsExactly(
                "Ready! Listening for webhook events (^C to quit)",
                "Forwarding to " + FORWARD_URL,
                "Your webhook signing secret is " + SECRET + " (your local app checks each event with it)",
                "");
    }

    @Test
    void shouldPrintSigningSecretRightBelowReadyAndBlankLineAfterItWhenNotForwarding() {

        // given
        ListenListener listener = givenListeningWithoutForwarding();
        given(webhookClient.field(READY, "signingSecret")).willReturn(Optional.of(SECRET));

        // when
        listener.onMessage(READY);

        // then
        assertThat(testConsole.output().lines()).containsExactly(
                "Ready! Listening for webhook events (^C to quit)",
                "Your webhook signing secret is " + SECRET + " (your local app checks each event with it)",
                "");
    }

    @Test
    void shouldPrintEventRightBelowReadyWhenThereIsNoSigningSecret() {

        // given
        ListenListener listener = givenListeningWithoutForwarding();
        given(webhookClient.field(READY, "signingSecret")).willReturn(Optional.empty());
        given(webhookClient.parse(MESSAGE)).willReturn(EVENT);

        // when
        listener.onMessage(READY);
        listener.onMessage(MESSAGE);

        // then
        assertThat(testConsole.output().lines()).satisfiesExactly(
                ready -> assertThat(ready).isEqualTo("Ready! Listening for webhook events (^C to quit)"),
                event -> assertThat(event).endsWith("-> job.completed [evt_1]"));
    }

    @Test
    void shouldWarnWhenSigningSecretChangedAfterReconnect() {

        // given
        ListenListener listener = givenListeningWithForwardUrl(FORWARD_URL);
        ListenMessage rotated = new ListenMessage("ready", null, null, "{\"type\":\"ready\",\"signingSecret\":\"whsec_new\"}");
        given(webhookClient.field(READY, "signingSecret")).willReturn(Optional.of(SECRET));
        given(webhookClient.field(rotated, "signingSecret")).willReturn(Optional.of("whsec_new"));

        // when
        listener.onMessage(READY);
        listener.onMessage(READY);
        listener.onMessage(rotated);

        // then
        assertThat(testConsole.output())
                .containsOnlyOnce("Your webhook signing secret is")
                .contains("The webhook signing secret changed. Your local app needs the new one: whsec_new");
    }

    @Test
    void shouldStopAndNameMemberWhenDisconnectedFromTheApp() {

        // given
        ListenListener listener = givenListeningWithForwardUrl(FORWARD_URL);
        given(webhookClient.field(DISCONNECTED, "by")).willReturn(Optional.of("Jane Doe"));

        // when
        listener.onMessage(DISCONNECTED);

        // then
        assertThat(testConsole.errors())
                .contains("Jane Doe disconnected this listener from the WhaleDoc app. Run whaledoc listen to start again.");
        then(connection).should().close();
    }

    @Test
    void shouldStopWithoutNameWhenDisconnectNamesNoOne() {

        // given
        ListenListener listener = givenListeningWithForwardUrl(FORWARD_URL);
        given(webhookClient.field(DISCONNECTED, "by")).willReturn(Optional.empty());

        // when
        listener.onMessage(DISCONNECTED);

        // then
        assertThat(testConsole.errors()).contains("This listener was disconnected from the WhaleDoc app.");
        then(connection).should().close();
    }

    @Test
    void shouldForwardSignedEventWhenForwardUrlIsGiven() {

        // given
        ListenListener listener = givenListeningWithForwardUrl("localhost:8080/events");
        given(webhookClient.parse(MESSAGE)).willReturn(EVENT);
        given(webhookClient.forward(URI.create(FORWARD_URL), EVENT))
                .willReturn(Optional.of(new ForwardResult.Answered(200, "ok", 12)));

        // when
        listener.onMessage(MESSAGE);

        // then
        assertThat(testConsole.output())
                .containsPattern("-> job\\.completed \\[evt_1]")
                .containsPattern("<- \\[200] POST http://localhost:8080/events \\[evt_1]");
    }

    @Test
    void shouldPrintOneLinePerEventWhenNotForwarding() {

        // given
        ListenListener listener = givenListeningWithoutForwarding();
        given(webhookClient.parse(MESSAGE)).willReturn(EVENT);

        // when
        listener.onMessage(MESSAGE);

        // then
        assertThat(testConsole.output()).containsPattern("\\d{2}:\\d{2}:\\d{2}  -> job\\.completed \\[evt_1]");
        then(webhookClient).should(never()).forward(any(), any());
    }

    @Test
    void shouldPrintPrettyJsonUnderEventLineWhenPrintJsonIsGiven() {

        // given
        givenUserIsLoggedInAndForwarding();
        commandLine.execute("--forward-to", FORWARD_URL, "--print-json");
        then(webhookClient).should().listen(eq(ACCESS_TOKEN), any(URI.class), anySet(), listenerCaptor.capture());
        given(webhookClient.parse(MESSAGE)).willReturn(EVENT);
        given(webhookClient.prettyJson(EVENT.body())).willReturn(PRETTY_JSON);
        given(webhookClient.forward(URI.create(FORWARD_URL), EVENT))
                .willReturn(Optional.of(new ForwardResult.Answered(200, "ok", 12)));

        // when
        listenerCaptor.getValue().onMessage(MESSAGE);

        // then
        assertThat(testConsole.output())
                .containsPattern("(?s)-> job\\.completed \\[evt_1].*" + Pattern.quote(PRETTY_JSON) + ".*<- \\[200]");
    }

    @Test
    void shouldSendLocalAnswerOnConnectionWhenEventIsForwarded() {

        // given
        ListenListener listener = givenListeningWithForwardUrl(FORWARD_URL);
        ForwardResult result = new ForwardResult.Answered(200, "ok", 12);
        given(webhookClient.parse(MESSAGE)).willReturn(EVENT);
        given(webhookClient.forward(URI.create(FORWARD_URL), EVENT)).willReturn(Optional.of(result));
        given(webhookClient.answerMessage(URI.create(FORWARD_URL), EVENT, result)).willReturn(ANSWER);

        // when
        listener.onMessage(MESSAGE);

        // then
        then(connection).should().send(ANSWER);
    }

    @Test
    void shouldSkipMessageWhenItsTypeIsUnknown() {

        // given
        ListenListener listener = givenListeningWithForwardUrl(FORWARD_URL);
        ListenMessage unknown = new ListenMessage("hello", null, null, "{\"type\":\"hello\"}");

        // when
        Throwable thrown = catchThrowable(() -> listener.onMessage(unknown));

        // then
        assertThat(thrown).isNull();
        then(webhookClient).should(never()).parse(any());
    }

    @Test
    void shouldPrintFailureAndKeepListeningWhenLocalEndpointIsUnreachable() {

        // given
        ListenListener listener = givenListeningWithForwardUrl(FORWARD_URL);
        given(webhookClient.parse(MESSAGE)).willReturn(EVENT);
        given(webhookClient.forward(any(), any())).willReturn(Optional.of(new ForwardResult.Unanswered(
                ForwardResult.Kind.CONNECTION_FAILED, "Unable to connect to localhost:8080. Is the server running?", 3)));

        // when
        Throwable thrown = catchThrowable(() -> listener.onMessage(MESSAGE));

        // then
        assertThat(thrown).isNull();
        assertThat(testConsole.output()).contains("failed Unable to connect to localhost:8080. Is the server running?");
    }

    @Test
    void shouldReturnErrorWithoutPrintingReadyWhenConnectionCannotBeOpened() {

        // given
        givenUserIsLoggedInAndConnecting();
        given(connection.connected()).willReturn(CompletableFuture.failedFuture(new ApiException("Unable to connect to WhaleDoc after 10 attempts.")));

        // when
        int exitCode = commandLine.execute();

        // then
        assertThat(exitCode).isEqualTo(1);
        assertThat(testConsole.output()).doesNotContain("Ready!");
        assertThat(testConsole.errors()).contains("Unable to connect to WhaleDoc after 10 attempts.");
    }

    @Test
    void shouldTellUserWhenConnectionDropsAndIsRestored() {

        // given
        ListenListener listener = givenListeningWithForwardUrl(FORWARD_URL);

        // when
        listener.onReconnecting(new Reconnect(3, 10, Duration.ofSeconds(4), null));
        listener.onReconnected();

        // then
        assertThat(testConsole.errors().lines().toList())
                .containsExactly("Connecting to WhaleDoc...", "! Connection lost. Reconnecting in 4s (attempt 3 of 10)...");
        assertThat(testConsole.output()).endsWith("+ Reconnected" + System.lineSeparator());
    }

    @Test
    void shouldLeaveOutWaitWhenReconnectingAtOnce() {

        // given
        ListenListener listener = givenListeningWithForwardUrl(FORWARD_URL);

        // when
        listener.onReconnecting(new Reconnect(1, 10, Duration.ZERO, null));

        // then
        assertThat(testConsole.errors()).contains("! Connection lost. Reconnecting (attempt 1 of 10)...");
    }

    @Test
    void shouldRejectCommandWhenForwardUrlIsInvalid() {

        // given
        given(configManager.load()).willReturn(createConfig(ACCESS_TOKEN));

        // when
        int exitCode = commandLine.execute("--forward-to", "ftp://localhost/events");

        // then
        assertThat(exitCode).isEqualTo(2);
        then(webhookClient).shouldHaveNoInteractions();
    }

    private ListenListener givenListeningWithoutForwarding() {

        givenUserIsLoggedInAndListening();
        commandLine.execute();
        then(webhookClient).should().listen(eq(ACCESS_TOKEN), anySet(), listenerCaptor.capture());

        return listenerCaptor.getValue();
    }

    // Runs the command and returns the handler it registered for incoming events
    private ListenListener givenListeningWithForwardUrl(String forwardUrl) {

        givenUserIsLoggedInAndForwarding();
        commandLine.execute("--forward-to", forwardUrl);
        then(webhookClient).should().listen(eq(ACCESS_TOKEN), any(URI.class), anySet(), listenerCaptor.capture());

        return listenerCaptor.getValue();
    }

    private void givenUserIsLoggedInAndListening() {

        givenUserIsLoggedInAndConnecting();
        given(connection.connected()).willReturn(CompletableFuture.completedFuture(null));
    }

    private void givenUserIsLoggedInAndForwarding() {

        given(configManager.load()).willReturn(createConfig(ACCESS_TOKEN));
        given(webhookClient.listen(eq(ACCESS_TOKEN), any(URI.class), anySet(), any())).willReturn(connection);
        given(connection.connected()).willReturn(CompletableFuture.completedFuture(null));
    }

    private void givenUserIsLoggedInAndConnecting() {

        given(configManager.load()).willReturn(createConfig(ACCESS_TOKEN));
        given(webhookClient.listen(eq(ACCESS_TOKEN), anySet(), any())).willReturn(connection);
    }

    private WhaleDocConfig createConfig(String accessToken) {

        return WhaleDocConfig.builder()
                .cliId("3f1b2c4d-5e6f-4a1b-9c2d-7e8f9a0b1c2d")
                .accessToken(accessToken)
                .build();
    }
}
