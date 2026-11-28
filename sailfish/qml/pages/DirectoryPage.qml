import QtQuick 2.6
import Sailfish.Silica 1.0

Page {
    id: page
    allowedOrientations: Orientation.All

    SilicaListView {
        id: list
        anchors.fill: parent
        model: controller.browseEntries

        header: Column {
            width: list.width

            PageHeader {
                title: qsTr("Nouvelle session")
                description: controller.browsePath
            }

            Button {
                anchors.horizontalCenter: parent.horizontalCenter
                text: qsTr("Créer la session ici")
                onClicked: {
                    controller.createSession(controller.browsePath)
                    pageStack.pop()
                }
            }

            SectionHeader { text: qsTr("Sous-répertoires") }
        }

        delegate: ListItem {
            width: list.width
            contentHeight: Theme.itemSizeMedium
            onClicked: controller.browse(modelData.path)

            Label {
                anchors {
                    left: parent.left
                    right: parent.right
                    leftMargin: Theme.horizontalPageMargin
                    rightMargin: Theme.horizontalPageMargin
                    verticalCenter: parent.verticalCenter
                }
                text: modelData.name
                truncationMode: TruncationMode.Fade
            }
        }

        PullDownMenu {
            MenuItem { text: qsTr("Répertoire parent"); onClicked: controller.browseUp() }
            MenuItem { text: qsTr("Répertoire courant de la session"); onClicked: controller.browseDefault() }
        }

        VerticalScrollDecorator { }

        ViewPlaceholder {
            enabled: controller.browseEntries.length === 0
            text: qsTr("Aucun sous-répertoire")
            hintText: controller.browsePath
        }
    }

    Component.onCompleted: controller.browseDefault()
}
