import QtQuick 2.6
import Sailfish.Silica 1.0

/**
 * Full-size, scrollable view of a table or ASCII diagram, so a wide block
 * stays readable after the inline view was scaled down to the screen width.
 */
Page {
    id: page
    property string diagramText
    allowedOrientations: Orientation.All

    SilicaFlickable {
        id: flick
        anchors.fill: parent
        contentWidth: diagram.width + 2 * Theme.horizontalPageMargin
        contentHeight: diagram.height + 2 * Theme.horizontalPageMargin
        flickableDirection: Flickable.HorizontalAndVerticalFlick
        boundsBehavior: Flickable.DragOverBounds

        Label {
            id: diagram
            x: Theme.horizontalPageMargin
            y: Theme.horizontalPageMargin
            text: page.diagramText
            textFormat: Text.PlainText
            wrapMode: Text.NoWrap
            font.family: "JetBrains Mono"
            font.pixelSize: Theme.fontSizeSmall
            font.letterSpacing: 0
        }
    }

    VerticalScrollDecorator { flickable: flick }
    HorizontalScrollDecorator { flickable: flick }
}
