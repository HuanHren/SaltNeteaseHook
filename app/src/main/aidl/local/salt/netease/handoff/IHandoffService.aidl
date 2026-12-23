package local.salt.netease.handoff;

import local.salt.netease.handoff.IHostCommand;
import local.salt.netease.handoff.IHostCallback;

interface IHandoffService {
    void registerHost(IHostCommand command);
    void unregisterHost(IHostCommand command);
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
