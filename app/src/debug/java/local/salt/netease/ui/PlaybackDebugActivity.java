package local.salt.netease.ui;

import android.app.Activity;
import android.os.Bundle;

import local.salt.netease.ui.data.HandoffController;

/** Debug-only ADB bridge for exercising the production AIDL host-control path. */
public final class PlaybackDebugActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String action = getIntent().getStringExtra("action");
        HandoffController controller = HandoffController.Companion.get(getApplicationContext());
        if (action != null) {
            switch (action) {
                case "next":
                    controller.next();
                    break;
                case "previous":
                    controller.previous();
                    break;
                case "toggle":
                    controller.toggle();
                    break;
                case "pause":
                    controller.pause();
                    break;
                case "circle":
                    controller.setQueueMode(0);
                    break;
                case "repeatOne":
                    controller.setQueueMode(1);
                    break;
                case "random":
                    controller.setQueueMode(2);
                    break;
                case "qualityStandard":
                    controller.setQuality(local.salt.netease.ncmapi.model.AudioLevel.STANDARD);
                    break;
                case "qualityLossless":
                    controller.setQuality(local.salt.netease.ncmapi.model.AudioLevel.LOSSLESS);
                    break;
                default:
                    break;
            }
        }
        finish();
    }
}
