import QtQuick 2.6
import Sailfish.Silica 1.0

Page {
    id: page
    allowedOrientations: Orientation.All

    SilicaFlickable {
        anchors.fill: parent
        contentHeight: content.height + Theme.paddingLarge

        Column {
            id: content
            width: parent.width
            spacing: Theme.paddingSmall

            PageHeader {
                title: qsTr("À propos")
                description: "codacom · GPL-3.0-or-later"
            }

            Label {
                x: Theme.horizontalPageMargin
                width: parent.width - 2 * Theme.horizontalPageMargin
                text: qsTr("Commander des sessions OpenCode depuis Android et Sailfish OS. Le texte complet de la licence est embarqué dans le binaire (harbour-codacom --licence) et affiché ci-dessous.")
                wrapMode: Text.Wrap
                color: Theme.secondaryColor
                font.pixelSize: Theme.fontSizeSmall
            }

            Label {
                x: Theme.horizontalPageMargin
                width: parent.width - 2 * Theme.horizontalPageMargin
                text: controller.licenseText()
                wrapMode: Text.Wrap
                textFormat: Text.PlainText
                font.family: "JetBrains Mono"
                font.pixelSize: Theme.fontSizeTiny
                color: Theme.secondaryColor
            }
        }

        VerticalScrollDecorator { }
    }
}
