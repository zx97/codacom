import QtQuick 2.6
import Sailfish.Silica 1.0

/**
 * Renders a table or ASCII diagram as a picture fitted to the available width:
 * the text keeps its natural layout (never wraps) and is scaled uniformly, so
 * columns stay aligned whatever the screen width. The tap opens the full-size
 * view with both scroll directions.
 */
Item {
    id: root
    property string text
    property string fontFamily: "JetBrains Mono"
    property real fontPixelSize: Theme.fontSizeExtraSmall
    property color textColor: Theme.primaryColor

    signal clicked()

    width: parent ? parent.width : 0
    height: Math.ceil(label.height * fit)

    readonly property real fit: Math.min(1, width / Math.max(1, label.implicitWidth))

    Label {
        id: label
        x: 0
        y: 0
        text: root.text
        textFormat: Text.PlainText
        wrapMode: Text.NoWrap
        font.family: root.fontFamily
        font.pixelSize: root.fontPixelSize
        font.letterSpacing: 0
        color: root.textColor
        transform: Scale {
            origin.x: 0
            origin.y: 0
            xScale: root.fit
            yScale: root.fit
        }
    }

    MouseArea {
        anchors.fill: parent
        onClicked: root.clicked()
    }
}
