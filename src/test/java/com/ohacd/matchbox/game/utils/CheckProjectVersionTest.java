package com.ohacd.matchbox.game.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckProjectVersionTest {

    @Test
    void sameVersionIsUpToDate() {
        assertTrue(CheckProjectVersion.isUpToDate("0.9.9", "0.9.9"));
        assertTrue(CheckProjectVersion.isUpToDate("0.9.9", "v0.9.9"));
    }

    @Test
    void runningAheadOfPublishedVersionIsUpToDate() {
        assertTrue(CheckProjectVersion.isUpToDate("0.9.9", "0.9.8"));
        assertTrue(CheckProjectVersion.isUpToDate("0.9.8", "0.9.7.1"));
        assertTrue(CheckProjectVersion.isUpToDate("0.9.10", "0.9.9"));
        assertTrue(CheckProjectVersion.isUpToDate("1.0", "0.9.9"));
    }

    @Test
    void olderVersionNeedsUpdate() {
        assertFalse(CheckProjectVersion.isUpToDate("0.9.8", "0.9.9"));
        assertFalse(CheckProjectVersion.isUpToDate("0.9.7", "0.9.7.1"));
        assertFalse(CheckProjectVersion.isUpToDate("0.9.9", "0.9.10"));
        assertFalse(CheckProjectVersion.isUpToDate("0.9.9", "1.0.0"));
    }

    @Test
    void trailingZeroesAndSuffixesAreIgnored() {
        assertTrue(CheckProjectVersion.isUpToDate("1.0", "1.0.0"));
        assertTrue(CheckProjectVersion.isUpToDate("0.9.9-SNAPSHOT", "0.9.9"));
        assertFalse(CheckProjectVersion.isUpToDate("0.9.8-paper", "0.9.9"));
    }

    @Test
    void updateIsOnlyAvailableWhenANewerVersionWasFetched() {
        assertTrue(CheckProjectVersion.isUpdateAvailable("0.9.8", "0.9.9"));
        assertFalse(CheckProjectVersion.isUpdateAvailable("0.9.9", "0.9.9"));
        assertFalse(CheckProjectVersion.isUpdateAvailable("1.0.0", "0.9.9"));
        assertFalse(CheckProjectVersion.isUpdateAvailable("0.9.9", null));
    }

    @Test
    void nonNumericVersionsFallBackToEquality() {
        assertTrue(CheckProjectVersion.isUpToDate("dev", "DEV"));
        assertFalse(CheckProjectVersion.isUpToDate("dev", "0.9.9"));
    }
}
