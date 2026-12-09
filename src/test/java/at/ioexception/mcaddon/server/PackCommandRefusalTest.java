package at.ioexception.mcaddon.server;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PackCommandRefusalTest {
    @Test
    void aCommandBedrockDoesNotHaveIsNamedAsSuch() {
        assertEquals("Bedrock has no command named nosuchcommand.", PackCommand.refusal("command nosuchcommand"));
    }

    @Test
    void aReasonWithDetailIsKeptWhole() {
        assertEquals("Java Edition cannot run this line: command ride, which names an entity Java does not have.",
            PackCommand.refusal("command ride, which names an entity Java does not have"));
    }
}
