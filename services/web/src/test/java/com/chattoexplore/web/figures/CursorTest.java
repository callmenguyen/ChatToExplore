package com.chattoexplore.web.figures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CursorTest {

    @Test
    void parsesAndFormatsIncludingBce() {
        assertEquals(new Cursor(-2524, 42), Cursor.parse("-2524:42"));
        assertEquals(new Cursor(1225, 7), Cursor.parse("1225:7"));
        assertEquals("-2524:42", new Cursor(-2524, 42).format());
        assertEquals(Cursor.parse(new Cursor(30, 1).format()), new Cursor(30, 1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1225", "1225:", ":7", "a:b", "1225:-1", "1225:7:9", "12.5:7", " 1225:7", "99999999999:1", "1:99999999999999999999"})
    void rejectsMalformed(String raw) {
        assertThrows(BadRequestException.class, () -> Cursor.parse(raw));
    }
}
