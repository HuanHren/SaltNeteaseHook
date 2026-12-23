package local.salt.netease.handoff;

import local.salt.netease.handoff.IHostCallback;

interface IHostCommand {
    int capabilities();
    void submit(String manifestUri, IHostCallback callback);
    void cancel(String requestId);
    void toggle();
    void next();
    void previous();
    void pause();
    void setQueueMode(int mode);
    void close();
}
