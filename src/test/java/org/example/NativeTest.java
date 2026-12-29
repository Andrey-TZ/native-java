package org.example;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NativeTest {
    private static final String EXAMPLE_LIBRARY = System.getProperty("example.library");
    private static final String C_LIBRARY = System.getProperty("os.name").startsWith("Mac")
            ? "libSystem.dylib" : "libc.so.6";

    interface ExampleLibrary {
        double calculate(int a, double b, float c);
        long identity64(long value);
        float half(float value);
        void store_value(int value);
        int read_value();
    }

    interface StandardLibrary {
        @NativeName("abs")
        int absoluteValue(int value);

        @NativeName("getpid")
        int getProcessId();
    }

    interface StringLibrary {
        @NativeName("ascii_length")
        long length(String text);
    }

    @Test
    void callsFunctionByMethodNameWithMixedArguments() {
        var library = Native.load(EXAMPLE_LIBRARY, ExampleLibrary.class);

        assertEquals(16.0, library.calculate(2, 3.5, 4.0f));
    }

    @Test
    void preservesLongValuesOutsideIntRange() {
        var library = Native.load(EXAMPLE_LIBRARY, ExampleLibrary.class);

        assertEquals(5_000_000_000L, library.identity64(5_000_000_000L));
        assertEquals(Long.MIN_VALUE, library.identity64(Long.MIN_VALUE));
    }

    @Test
    void acceptsAndReturnsFloat() {
        var library = Native.load(EXAMPLE_LIBRARY, ExampleLibrary.class);

        assertEquals(-1.25f, library.half(-2.5f));
    }

    @Test
    void storesAndReadsValuesOnRepeatedCalls() {
        var library = Native.load(EXAMPLE_LIBRARY, ExampleLibrary.class);

        library.store_value(42);
        assertEquals(42, library.read_value());

        library.store_value(-7);
        assertEquals(-7, library.read_value());
    }

    @Test
    void usesNativeNameForSystemFunctions() {
        var libc = Native.load(C_LIBRARY, StandardLibrary.class);

        assertEquals(42, libc.absoluteValue(-42));
        assertEquals(ProcessHandle.current().pid(), libc.getProcessId());
    }

    @Test
    void callsTwoLibrariesAlternately() {
        var example = Native.load(EXAMPLE_LIBRARY, ExampleLibrary.class);
        var libc = Native.load(C_LIBRARY, StandardLibrary.class);

        assertEquals(2.0f, example.half(4.0f));
        assertEquals(5, libc.absoluteValue(-5));
        assertEquals(3.0f, example.half(6.0f));
        assertEquals(8, libc.absoluteValue(-8));
    }

    @Test
    void returnsLengthOfAsciiString() {
        var library = Native.load(EXAMPLE_LIBRARY, StringLibrary.class);

        assertEquals(5L, library.length("Hello"));
    }

    @Test
    void returnsZeroForEmptyString() {
        var library = Native.load(EXAMPLE_LIBRARY, StringLibrary.class);

        assertEquals(0L, library.length(""));
    }

    @Test
    void rejectsEmbeddedNullCharacter() {
        var library = Native.load(EXAMPLE_LIBRARY, StringLibrary.class);

        assertThrows(IllegalArgumentException.class, () -> library.length("Hello\0World"));
    }

    @Test
    void rejectsNonAsciiString() {
        var library = Native.load(EXAMPLE_LIBRARY, StringLibrary.class);

        assertThrows(IllegalArgumentException.class, () -> library.length("Привет"));
    }

    @Test
    void rejectsNullString() {
        var library = Native.load(EXAMPLE_LIBRARY, StringLibrary.class);

        assertThrows(IllegalArgumentException.class, () -> library.length(null));
    }

    @Test
    void rejectsMissingLibrary(@TempDir Path directory) {
        String missing = directory.resolve("missing").toString();

        assertThrows(IllegalArgumentException.class, () -> Native.load(missing, ExampleLibrary.class));
    }

    @Test
    void rejectsInvalidLibrary(@TempDir Path directory) throws IOException {
        Path file = Files.writeString(directory.resolve("invalid"), "Not a native library");

        assertThrows(IllegalArgumentException.class, () -> Native.load(file.toString(), ExampleLibrary.class));
    }

    @Test
    void reportsMissingFunction() {
        interface MissingFunction {
            int missingFunction();
        }

        var error = assertThrows(NoSuchElementException.class,
                () -> Native.load(EXAMPLE_LIBRARY, MissingFunction.class));
        assertTrue(error.getMessage().contains("missingFunction"));
    }

    @Test
    void rejectsUnsupportedParameterType() {
        interface InvalidParameter {
            long identity64(boolean value);
        }

        var error = assertThrows(UnsupportedOperationException.class,
                () -> Native.load(EXAMPLE_LIBRARY, InvalidParameter.class));
        assertTrue(error.getMessage().contains("boolean"));
    }

    @Test
    void rejectsUnsupportedReturnType() {
        interface InvalidReturn {
            boolean read_value();
        }

        var error = assertThrows(UnsupportedOperationException.class,
                () -> Native.load(EXAMPLE_LIBRARY, InvalidReturn.class));
        assertTrue(error.getMessage().contains("boolean"));
    }
}
