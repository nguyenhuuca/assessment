package com.canhlabs.funnyapp.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LikePatternTest {

    @Test
    void contains_trimsLowercasesAndWraps() {
        assertEquals("%hello world%", LikePattern.contains("  Hello World "));
    }

    @Test
    void contains_escapesBackslashPercentUnderscore() {
        assertEquals("%a\\\\b\\%c\\_d%", LikePattern.contains("a\\b%c_d"));
    }

    @Test
    void contains_capsAt100Chars() {
        assertEquals("%" + "x".repeat(100) + "%", LikePattern.contains("x".repeat(250)));
    }
}
