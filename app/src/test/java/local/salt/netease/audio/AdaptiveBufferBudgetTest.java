package local.salt.netease.audio;
import org.junit.Test;
import static org.junit.Assert.*;
import static local.salt.netease.audio.AdaptiveBufferBudget.*;

public class AdaptiveBufferBudgetTest {
    private static final long M = MIB;
    private Decision decide(long reliableBitrate, long consumed, long progress, long headroom, long resident, Pressure pressure, State state) {
        return plan(reliableBitrate, consumed, progress, headroom, resident, pressure, state);
    }
    @Test public void bitrateAdaptsToQualityInsteadOfFixedOneMib() {
        Decision standard = decide(320_000,0,0,32*M,0,Pressure.NORMAL,State.CURRENT);
        assertEquals(M,standard.targetAheadBytes);
        assertTrue(standard.estimatedCoverageMillis >= 24_000);
        Decision lossless = decide(1_411_200,0,0,32*M,M,Pressure.NORMAL,State.CURRENT);
        assertTrue(lossless.targetAheadBytes >= 4*M);
        assertTrue(lossless.estimatedCoverageMillis >= 24_000);
        assertEquals(M,lossless.nextBatchBytes);
        assertFalse(lossless.targetLimited);
    }
    @Test public void highestBitrateReportsShortCoverageAtHardCap() {
        Decision high = decide(9_216_000,0,0,32*M,12*M,Pressure.NORMAL,State.CURRENT);
        assertEquals(16*M,high.targetAheadBytes);
        assertTrue(high.targetLimited);
        assertTrue(high.estimatedCoverageMillis < 24_000);
        assertEquals(M,high.nextBatchBytes);
        assertEquals(0,decide(9_216_000,0,0,32*M,16*M,Pressure.NORMAL,State.CURRENT).nextBatchBytes);
    }
    @Test public void verifiedMeasuredRateCanRaiseMetadataEstimateButShortSampleCannot() {
        Decision burst = decide(320_000,2*M,100,32*M,0,Pressure.NORMAL,State.CURRENT);
        assertEquals(M,burst.targetAheadBytes);
        Decision sustained = decide(320_000,2*M,5000,32*M,0,Pressure.NORMAL,State.CURRENT);
        assertTrue(sustained.targetAheadBytes >= 9*M);
        assertEquals(2*M*8*1000/5000,sustained.effectiveBitsPerSecond);
    }
    @Test public void unknownBitrateAndUnknownHeadroomStayConservative() {
        Decision unknown = decide(0,0,0,32*M,0,Pressure.NORMAL,State.CURRENT);
        assertEquals(M,unknown.targetAheadBytes);
        assertEquals(-1,unknown.estimatedCoverageMillis);
        Decision unknownMemory = decide(9_216_000,0,0,-1,0,Pressure.NORMAL,State.CURRENT);
        assertEquals(M,unknownMemory.targetAheadBytes);
        assertTrue(unknownMemory.targetLimited);
        assertEquals(0,decide(320_000,0,0,0,0,Pressure.NORMAL,State.CURRENT).targetAheadBytes);
    }
    @Test public void lowMemoryShrinksAndSeekOrRevocationImmediatelyDropsSpeculation() {
        Decision low = decide(9_216_000,0,0,32*M,8*M,Pressure.LOW,State.CURRENT);
        assertEquals(2*M,low.targetAheadBytes);
        assertEquals(6*M,low.evictAheadBytes);
        assertEquals(0,low.nextBatchBytes);
        for(State state : new State[]{State.SEEKING,State.REVOKED,State.UNPROVEN}) {
            Decision stop = decide(9_216_000,0,0,32*M,8*M,Pressure.NORMAL,state);
            assertEquals(0,stop.targetAheadBytes); assertEquals(0,stop.nextBatchBytes); assertEquals(8*M,stop.evictAheadBytes);
        }
        assertEquals(8*M,decide(9_216_000,0,0,32*M,8*M,Pressure.CRITICAL,State.CURRENT).evictAheadBytes);
    }
    @Test public void extraMemoryBudgetAndPartialBatchAreStrictAndOverflowSafe() {
        long cap = 3*M + BLOCK_BYTES/2;
        Decision decision = decide(Long.MAX_VALUE,Long.MAX_VALUE,5000,cap,3*M-BLOCK_BYTES,Pressure.NORMAL,State.CURRENT);
        assertEquals(3*M,decision.targetAheadBytes);
        assertEquals(BLOCK_BYTES,decision.nextBatchBytes);
        assertTrue(decision.targetLimited);
        assertEquals(0,decide(320_000,0,0,BLOCK_BYTES-1,0,Pressure.NORMAL,State.CURRENT).targetAheadBytes);
    }
    @Test public void speculativeFailureRetainsAlreadyBufferedBytesButDoesNotRefill() {
        Decision failed = decide(9_216_000,0,0,32*M,5*M,Pressure.NORMAL,State.SPECULATION_FAILED);
        assertTrue(failed.cancelled); assertEquals(5*M,failed.targetAheadBytes);
        assertEquals(0,failed.nextBatchBytes); assertEquals(0,failed.evictAheadBytes);
        Decision consumed = decide(9_216_000,0,0,32*M,2*M,Pressure.NORMAL,State.SPECULATION_FAILED);
        assertEquals(2*M,consumed.targetAheadBytes); assertEquals(0,consumed.nextBatchBytes);
        assertEquals(3*M,decide(9_216_000,0,0,32*M,5*M,Pressure.LOW,State.SPECULATION_FAILED).evictAheadBytes);
    }
    @Test public void repeatedOneMibBatchPlansNeverOvershootTotalAdaptiveTarget() {
        long resident = 0; int batches = 0;
        while(true) {
            Decision next = decide(4_608_000,0,0,32*M,resident,Pressure.NORMAL,State.CURRENT);
            if(next.nextBatchBytes==0) {
                assertEquals(next.targetAheadBytes,resident);
                assertTrue(next.estimatedCoverageMillis>=TARGET_MS); break;
            }
            assertTrue(next.nextBatchBytes<=M); resident+=next.nextBatchBytes;
            assertTrue(resident<=next.targetAheadBytes); assertTrue(++batches<=16);
        }
        assertTrue(batches>1);
    }
}
