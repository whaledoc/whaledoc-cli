package io.whaledoc.commands.webhook;

import io.whaledoc.console.TerminalCapabilities;
import io.whaledoc.console.TestConsole;
import io.whaledoc.webhook.ForwardResult;
import io.whaledoc.webhook.SignedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EventPrinterTest {

    private static final TerminalCapabilities COLOR_TERMINAL = new TerminalCapabilities(true, true, true, true);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-24T22:56:02Z"), ZoneOffset.UTC);
    private static final String APP_URL = "https://app.example.com";
    private static final String EVENT_ID = "evt_1";
    private static final URI TARGET = URI.create("http://localhost:8080/events");
    private static final String ESC = "\u001B";
    private static final String DIM_TIMESTAMP = ESC + "[2m2026-10-24 22:56:02" + ESC + "[0m";
    private static final String DIM_ID = ESC + "[2m[" + EVENT_ID + "]" + ESC + "[0m";

    @ParameterizedTest
    @ValueSource(strings = {"job.completed", "job.failed", "template.published"})
    void shouldPrintTypeAsBoldLinkWithoutColorWhenTerminalHasColors(String type) {

        // given
        TestConsole testConsole = TestConsole.withCapabilities(COLOR_TERMINAL);
        String link = ESC + "]8;;" + APP_URL + "/settings/webhooks?tab=events&event=" + EVENT_ID + ESC + "\\"
                + ESC + "[1m" + type + ESC + "[0m" + ESC + "]8;;" + ESC + "\\";

        // when
        createPrinter(testConsole).printEvent(createEvent(type));

        // then
        assertThat(testConsole.output())
                .isEqualToIgnoringNewLines(DIM_TIMESTAMP + "  → " + link + " " + DIM_ID);
    }

    @ParameterizedTest
    @CsvSource({"200, 92", "299, 92", "300, 33", "399, 33", "400, 91", "404, 91", "500, 91"})
    void shouldColorOnlyStatusNumberWhenEndpointAnswers(int status, String colorCode) {

        // given
        TestConsole testConsole = TestConsole.withCapabilities(COLOR_TERMINAL);
        String statusLabel = "[" + ESC + "[" + colorCode + "m" + status + ESC + "[0m]";

        // when
        createPrinter(testConsole).printForwarded(TARGET, createEvent("job.completed"), createAnsweredResult(status));

        // then
        assertThat(testConsole.output())
                .isEqualToIgnoringNewLines(DIM_TIMESTAMP + "  ← " + statusLabel + " POST " + TARGET + " " + DIM_ID);
    }

    @Test
    void shouldPrintRedFailedWithDimReasonWhenEndpointGivesNoAnswer() {

        // given
        TestConsole testConsole = TestConsole.withCapabilities(COLOR_TERMINAL);
        ForwardResult result = new ForwardResult.Unanswered(ForwardResult.Kind.CONNECTION_FAILED, "No connection", 3);
        String outcome = ESC + "[31mfailed" + ESC + "[0m " + ESC + "[2mNo connection" + ESC + "[0m";

        // when
        createPrinter(testConsole).printForwarded(TARGET, createEvent("job.completed"), result);

        // then
        assertThat(testConsole.output())
                .isEqualToIgnoringNewLines(DIM_TIMESTAMP + "  ← " + outcome + " " + DIM_ID);
    }

    @Test
    void shouldPrintPlainLinesWhenTerminalHasNoColors() {

        // given
        TestConsole testConsole = TestConsole.plain();
        EventPrinter printer = createPrinter(testConsole);
        SignedEvent event = createEvent("job.failed");

        // when
        printer.printEvent(event);
        printer.printForwarded(TARGET, event, createAnsweredResult(500));

        // then
        assertThat(testConsole.output().lines()).containsExactly(
                "2026-10-24 22:56:02  -> job.failed [evt_1]",
                "2026-10-24 22:56:02  <- [500] POST http://localhost:8080/events [evt_1]");
    }

    private static EventPrinter createPrinter(TestConsole testConsole) {

        return new EventPrinter(testConsole.console(), CLOCK, APP_URL);
    }

    private static SignedEvent createEvent(String type) {

        return new SignedEvent(EVENT_ID, type, Map.of(), "{}");
    }

    private static ForwardResult createAnsweredResult(int status) {

        return new ForwardResult.Answered(status, "", 12);
    }
}
