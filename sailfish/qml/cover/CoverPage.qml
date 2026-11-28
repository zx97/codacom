import QtQuick 2.6
import Sailfish.Silica 1.0

CoverBackground {
    Label {
        id: title
        anchors {
            top: parent.top
            topMargin: Theme.paddingLarge
            horizontalCenter: parent.horizontalCenter
        }
        text: "codacom"
        font.pixelSize: Theme.fontSizeLarge
        color: Theme.highlightColor
    }

    Column {
        anchors.centerIn: parent
        spacing: Theme.paddingSmall
        width: parent.width - 2 * Theme.paddingLarge

        Label {
            width: parent.width
            horizontalAlignment: Text.AlignHCenter
            text: controller.connected
                  ? (controller.hostTitle.length > 0 ? controller.hostTitle : qsTr("connecté"))
                  : qsTr("hors ligne")
            color: Theme.primaryColor
            truncationMode: TruncationMode.Fade
        }

        Label {
            width: parent.width
            horizontalAlignment: Text.AlignHCenter
            text: controller.openTabs.length > 1
                  ? qsTr("%1 sessions").arg(controller.openTabs.length)
                  : qsTr("%1 session").arg(controller.openTabs.length)
            font.pixelSize: Theme.fontSizeExtraSmall
            color: Theme.secondaryColor
        }
    }
}
