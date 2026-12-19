package com.example.kafkalab.errors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.example.kafkalab.errors.ProcessingExceptions.FatalProcessingException;
import com.example.kafkalab.errors.ProcessingExceptions.TransientProcessingException;

/**
 * The business logic behind the Phase 5 listeners, tested WITHOUT Kafka.
 * Keeping listener methods thin (parse → delegate) is what makes this possible: retry/DLT wiring is
 * tested once with a broker (ErrorsIntegrationTest), the logic itself here in milliseconds.
 */
class CommandProcessorTest {

    private final ErrorLog log = new ErrorLog();
    private final CommandProcessor processor = new CommandProcessor(log);

    @Test
    void transientCommand_failsExactlyNTimes_thenSucceeds() {
        String wire = "TRANSIENT:2:cmd-1";

        assertThatThrownBy(() -> processor.process("blocking", "t", wire)).isInstanceOf(TransientProcessingException.class);
        assertThatThrownBy(() -> processor.process("blocking", "t", wire)).isInstanceOf(TransientProcessingException.class);
        processor.process("blocking", "t", wire);

        assertThat(log.events("cmd-1")).extracting(ErrorLog.Event::type)
                .containsExactly("ATTEMPT_FAILED", "ATTEMPT_FAILED", "SUCCEEDED");
    }

    @Test
    void attemptsAreCountedPerFlow() {
        String wire = "TRANSIENT:1:cmd-2";
        assertThatThrownBy(() -> processor.process("blocking", "t", wire)).isInstanceOf(TransientProcessingException.class);
        // the same command in another flow starts from attempt 1 again
        assertThatThrownBy(() -> processor.process("nonblocking", "t", wire)).isInstanceOf(TransientProcessingException.class);
    }

    @Test
    void fatalCommand_isNotRetryableType() {
        assertThatThrownBy(() -> processor.process("blocking", "t", "FATAL:0:cmd-3"))
                .isInstanceOf(FatalProcessingException.class);
    }

    @Test
    void alwaysFailing_succeedsOnceTheBugIsFixed_theDltReplayStory() {
        assertThatThrownBy(() -> processor.process("blocking", "t", "ALWAYS:0:cmd-4"))
                .isInstanceOf(TransientProcessingException.class);
        processor.setBugFixed(true);
        processor.process("blocking", "t", "ALWAYS:0:cmd-4");
        assertThat(log.events("cmd-4")).last().extracting(ErrorLog.Event::type).isEqualTo("SUCCEEDED");
    }

    @Test
    void malformedPayload_isFatal_soItGoesStraightToTheDlt() {
        assertThatThrownBy(() -> processor.process("blocking", "t", "garbage")).isInstanceOf(FatalProcessingException.class);
        assertThatThrownBy(() -> Command.fromSpec("EXPLODE")).isInstanceOf(IllegalArgumentException.class);
        assertThat(Command.fromSpec("transient").failTimes()).isEqualTo(1);
    }
}
