import QtQuick 2.6
import Sailfish.Silica 1.0
import Nemo.KeepAlive 1.2
import Nemo.Notifications 1.0
import "pages"
import "cover"

ApplicationWindow {
    id: app

    initialPage: Component { HostsPage { } }
    cover: Component { CoverPage { } }

    // In-app banner for errors and transient messages from the controller.
    Notification {
        id: banner
        appName: "codacom"
        replacesId: 0
        previewBody: ""

        function show(text) {
            previewBody = text
            publish()
        }
    }

    Connections {
        target: controller
        onToast: banner.show(text)
    }

    // Same behaviour as the Android client: the workspace keeps the screen on.
    KeepAlive {
        enabled: controller.connected && controller.openTabs.length > 0
    }
}
