package local.salt.netease.host;

import static org.junit.Assert.*;
import org.junit.Test;

public class HostDirectDiagnosticsTest {
    public enum Mode { DIRECT, AUDIO_TRACK }
    public static final class Player {
        @Override public String toString() { throw new AssertionError("Do not stringify player"); }
    }
    public static final class Output {
        public static final Output \u052d = new Output();
        public static Player \u0781 = new Player();
        static Mode mode = Mode.DIRECT;
        static float gain = 0.6f;
        public Mode \u0787() { return mode; }
        public static float \u0789() { return gain; }
    }
    public static final class BadOutput {
        public static final BadOutput \u052d = new BadOutput();
        public static Object \u0781 = new Player(); // incorrect field type
        public Mode \u0787() { return Mode.DIRECT; }
        public static float \u0789() { return 0f; }
    }

    @Test public void currentDirectInstanceIsHashedWithoutCallingItsToString() throws Exception {
        HostDirectDiagnostics.Binding binding = HostDirectDiagnostics.bind(Output.class, Mode.class, Player.class);
        assertNotNull(binding);
        Output.mode = Mode.DIRECT;
        Output.gain = 0.6f;
        String first = binding.observe();
        assertTrue(first.contains("engine=DIRECT"));
        assertTrue(first.contains("hostConfiguredGain=0.600"));
        assertTrue(first.contains("directPlayerIdentity=" + Integer.toHexString(System.identityHashCode(Output.\u0781))));
        Output.mode = Mode.AUDIO_TRACK;
        assertTrue(binding.observe().contains("directPlayerIdentity=not_applicable"));
        Output.mode = Mode.DIRECT;
        Output.\u0781 = null;
        assertTrue(binding.observe().contains("directPlayerIdentity=unknown"));
        Output.\u0781 = new Player();
    }

    @Test public void badSignatureIsRejectedAndOldVersionsAreSkipped() {
        assertNull(HostDirectDiagnostics.bind(BadOutput.class, Mode.class, Player.class));
        assertNull(HostDirectDiagnostics.forContract(SaltHostContract.forVersion(2026122201L), null));
        assertNull(HostDirectDiagnostics.forContract(null, null));
    }
}
