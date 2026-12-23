package local.salt.netease.handoff;

interface IHostCallback {
    void onReceipt(String requestId, String queueId, long revision, String entryId,
                   long sequence, int state, long positionMs, String reason);
}
