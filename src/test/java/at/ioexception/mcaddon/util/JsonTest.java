package at.ioexception.mcaddon.util;

import at.ioexception.mcaddon.pack.GapReport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonTest {
    @ParameterizedTest(name = "{0} reads as {1}")
    @CsvSource(delimiter = '|', value = {
        "2.5                                   | 2.5",
        "-3                                    | -3",
        "'\"4\"'                               | 4",
        "'\" 0.25 \"'                          | 0.25",
        "true                                  | 1",
        "false                                 | 0",
        "[7, 9]                                | 7",
        "'[\"8\", 1]'                        | 8",
        "{\"range_min\": 2, \"range_max\": 4}  | 3",
        "{\"range_min\": \"1\", \"range_max\": 2} | 1.5",
    })
    void aValueBedrockReadsAsANumberIsThatNumber(String json, double expected) {
        assertEquals(expected, Json.number(Json.parse("{\"field\": " + json + "}").getAsJsonObject(), "field", -1));
    }

    @ParameterizedTest(name = "{0} falls back and is named")
    @CsvSource(delimiter = '|', value = {
        "'\"fast\"'",
        "[]",
        "{\"range_min\": 2}",
        "{\"value\": 2}",
        "'[\"x\"]'",
    })
    void aValueThatIsNoNumberFallsBackAndIsNamed(String json) {
        GapReport report = new GapReport();
        double read = report.during(() ->
            Json.number(Json.parse("{\"field\": " + json + "}").getAsJsonObject(), "field", -1));

        assertEquals(-1, read);
        assertTrue(report.answers().stream().anyMatch(line -> line.contains(Json.parse(json).toString())),
            report.answers().toString());
    }

    @Test
    void aMissingOrNullFieldFallsBackUnnamed() {
        GapReport report = new GapReport();
        report.during(() -> {
            assertEquals(5, Json.number(Json.parse("{}").getAsJsonObject(), "field", 5));
            assertEquals(5, Json.number(Json.parse("{\"field\": null}").getAsJsonObject(), "field", 5));
            assertEquals(5, Json.number(null, "field", 5));
        });
        assertTrue(report.isEmpty());
    }

    @Test
    void aNumberNoPackWroteFallsBackUnnamed() {
        GapReport report = new GapReport();
        double read = report.during(() ->
            Json.numberWithoutReport(Json.parse("{\"field\": \"fast\"}").getAsJsonObject(), "field", -1));

        assertEquals(-1, read);
        assertTrue(report.isEmpty(), report.answers().toString());
        assertEquals(3, Json.numberWithoutReport(Json.parse("{\"field\": \"3\"}").getAsJsonObject(), "field", -1));
    }
}
