// Copyright (c)2026 Jython Developers.
// Licensed to PSF under a contributor agreement.
package org.python.util;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.python.support.InterpreterError;
import org.python.core.CPython311Code;
import org.python.core.Interpreter;
import org.python.core.PyModule;
import org.python.modules.MarshalModule;

/**
 * Compile interactive input to code objects for the {@link Repl}.
 * <p>
 * Jython 3 does not yet have its own compiler, so we delegate
 * compilation to a CPython subprocess of the version whose byte code
 * {@code CPython311Frame} executes. The subprocess runs the script
 * {@code repl_compiler.py} (a resource alongside this class), which
 * uses {@code codeop.compile_command(source, "<stdin>", "single")} and
 * returns the code object in {@code marshal} format.
 */
class ReplCompiler implements AutoCloseable {

    /** System property naming the CPython executable. */
    static final String CPYTHON_PROPERTY = "jython.cpython";
    /** Environment variable naming the CPython executable. */
    static final String CPYTHON_ENV = "JYTHON_CPYTHON";
    /** Executable used when neither property nor variable is set. */
    static final String CPYTHON_DEFAULT = "python";

    private static final String SCRIPT = "repl_compiler.py";

    /** The result of compiling some source. */
    sealed interface Result {}

    /**
     * The source is a complete statement.
     *
     * @param code compiled from the source
     */
    record Code(CPython311Code code) implements Result {}

    /** The source is incomplete: more lines are needed. */
    record Incomplete() implements Result {}

    /**
     * The source cannot be compiled.
     *
     * @param message describing the error (as CPython reports it)
     */
    record Error(String message) implements Result {}

    /** The CPython executable in use. */
    final String executable;

    /** An instance of the marshal module. */
    private final MarshalModule marshal;

    /** Private directory holding the copy of the script CPython runs. */
    private final Path scriptDir;
    private final Process process;
    private final DataOutputStream toCompiler;
    private final DataInputStream fromCompiler;

    /**
     * Start a compiler subprocess using the executable named by
     * {@link #findExecutable()}.
     *
     * @throws IOException if the subprocess cannot be started
     */
    ReplCompiler() throws IOException { this(findExecutable()); }

    /**
     * Start a compiler subprocess using the given CPython executable.
     *
     * @param executable CPython to run
     * @throws IOException if the subprocess cannot be started
     */
    ReplCompiler(String executable) throws IOException {
        this.executable = executable;

        /*
         * There is no import subsystem as yet, so add and initialise the
         * marshal module by hand.
         */
        this.marshal = new MarshalModule();
        this.marshal.exec();

        /*
         * Run the script from a file, not with -c: on Windows, Java does
         * not escape the double quotes in a -c argument, which corrupts it.
         */
        this.scriptDir = Files.createTempDirectory("jython-repl");
        Path script = scriptDir.resolve(SCRIPT);
        // -I: ignore PYTHON* variables, user site and script dir; -u: unbuffered
        ProcessBuilder pb = new ProcessBuilder(
                List.of(executable, "-I", "-u", script.toString()));
        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        try {
            copyScript(script);
            this.process = pb.start();
        } catch (IOException ioe) {
            deleteScript();
            throw new IOException(String.format(
                    "cannot run CPython '%s' to compile (set -D%s or %s): %s", executable,
                    CPYTHON_PROPERTY, CPYTHON_ENV, ioe.getMessage()), ioe);
        }
        this.toCompiler = new DataOutputStream(process.getOutputStream());
        this.fromCompiler = new DataInputStream(process.getInputStream());
    }

    /**
     * The CPython executable to use: the system property
     * {@value #CPYTHON_PROPERTY}, else the environment variable
     * {@value #CPYTHON_ENV}, else {@value #CPYTHON_DEFAULT}.
     *
     * @return name or path of the executable
     */
    static String findExecutable() {
        String exe = System.getProperty(CPYTHON_PROPERTY);
        if (exe == null || exe.isEmpty()) { exe = System.getenv(CPYTHON_ENV); }
        if (exe == null || exe.isEmpty()) { exe = CPYTHON_DEFAULT; }
        return exe;
    }

    /**
     * Compile the source as interactive input.
     *
     * @param source to compile (possibly several lines)
     * @return the outcome
     * @throws IOException if communication with CPython fails
     */
    Result compile(String source) throws IOException {
        byte[] request = source.getBytes(StandardCharsets.UTF_8);
        try {
            toCompiler.writeInt(request.length);
            toCompiler.write(request);
            toCompiler.flush();

            int n = fromCompiler.readInt();
            byte[] reply = fromCompiler.readNBytes(n);
            if (reply.length != n || n < 1) {
                throw new IOException("short reply from CPython compiler");
            }
            return switch (reply[0]) {
                case 'C' -> new Code(readCode(reply));
                case 'I' -> new Incomplete();
                case 'E' -> new Error(
                        new String(reply, 1, n - 1, StandardCharsets.UTF_8).stripTrailing());
                default -> throw new IOException("bad reply from CPython compiler");
            };
        } catch (IOException ioe) {
            if (!process.isAlive()) {
                throw new IOException(String.format("CPython compiler '%s' exited (status %d)",
                        executable, process.exitValue()), ioe);
            }
            throw ioe;
        }
    }

    /** Close the subprocess input, and wait (briefly) for it to exit. */
    @Override
    public void close() {
        try {
            toCompiler.close();
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroy();
            }
        } catch (IOException | InterruptedException e) {
            process.destroy();
        } finally {
            deleteScript();
        }
    }

    /** Decode the marshalled code object after the status byte. */
    private CPython311Code readCode(byte[] reply) {
        byte[] data = Arrays.copyOfRange(reply, 1, reply.length);
        Object o = marshal.new BytesReader(data).readObject();
        if (o instanceof CPython311Code code) { return code; }
        throw new InterpreterError("CPython compiler did not return a code object");
    }

    /** Copy the compiler script from our resources to the given file. */
    private static void copyScript(Path script) throws IOException {
        try (InputStream s = ReplCompiler.class.getResourceAsStream(SCRIPT)) {
            if (s == null) { throw new IOException("missing resource " + SCRIPT); }
            Files.copy(s, script);
        }
    }

    /** Delete the copy of the script and its directory, if we can. */
    private void deleteScript() {
        try {
            Files.deleteIfExists(scriptDir.resolve(SCRIPT));
            Files.deleteIfExists(scriptDir);
        } catch (IOException e) {
            // Leave it for the system to clean up
        }
    }
}
