package local.salt.netease.host;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

/** Guards against reintroducing JADX presentation aliases as DEX reflection names. */
public class Salt1300ContractTest {
    @Test
    public void submitAndObserverNamesUseVerifiedRawIdentifiers() {
        assertEquals("\u0865", Salt1300Contract.SUBMIT_QUEUE);
        assertEquals("\u088e", Salt1300Contract.PLAYBACK_PUBLICATION);
        assertEquals("\u058f", Salt1300Contract.QUEUE_PUBLICATION);
        assertEquals("\u079e", Salt1300Contract.MEDIA_SESSION_PUBLICATION);
        assertFalse(Salt1300Contract.SUBMIT_QUEUE.startsWith("m136"));
    }

    @Test
    public void fieldsAndAliasedClassUseVerifiedRawIdentifiers() {
        assertEquals("\u037f", Salt1300Contract.CONTROLLER_INSTANCE);
        assertEquals("\u0791", Salt1300Contract.QUEUE_FLOW);
        assertEquals("\u0865", Salt1300Contract.CURRENT_SONG_FLOW);
        assertEquals("\u0870", Salt1300Contract.PLAYING_FLOW);
        assertEquals("\u0528", Salt1300Contract.NORMAL_QUEUE);
        assertEquals("\u0529", Salt1300Contract.NORMAL_INDEX);
        assertEquals("\u052a", Salt1300Contract.RANDOM_QUEUE);
        assertEquals("\u052b", Salt1300Contract.RANDOM_INDEX);
        assertEquals("\u052d", Salt1300Contract.OUTPUT_SINGLETON);
        assertEquals("\u0528", Salt1300Contract.MEDIA_POSITION);
        assertEquals("androidx.media3.\u0d32", Salt1300Contract.SNAPSHOT_PARAMETER_CLASS);
    }
}
