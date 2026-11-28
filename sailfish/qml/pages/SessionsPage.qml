import QtQuick 2.6
import Sailfish.Silica 1.0

Page {
    id: page
    allowedOrientations: Orientation.All

    SilicaListView {
        id: list
        anchors.fill: parent
        model: controller.sessions

        header: Column {
            width: list.width

            PageHeader {
                title: controller.hostTitle.length > 0 ? controller.hostTitle : "codacom"
                description: controller.statusText
            }

            Label {
                visible: controller.reconnecting
                x: Theme.horizontalPageMargin
                width: parent.width - 2 * Theme.horizontalPageMargin
                text: qsTr("Connexion perdue, reconnexion…")
                color: Theme.highlightColor
                font.pixelSize: Theme.fontSizeExtraSmall
            }

            SectionHeader { text: qsTr("Sessions opencode") }
        }

        delegate: ListItem {
            id: delegate
            width: list.width
            contentHeight: Theme.itemSizeLarge

            onClicked: {
                controller.openSession(modelData.id)
                pageStack.push(Qt.resolvedUrl("SessionPage.qml"))
            }

            Rectangle {
                id: dot
                anchors {
                    left: parent.left
                    leftMargin: Theme.horizontalPageMargin
                    verticalCenter: parent.verticalCenter
                }
                width: Theme.paddingSmall
                height: width
                radius: width / 2
                color: modelData.running ? Theme.highlightColor : Theme.secondaryColor
            }

            Column {
                anchors {
                    left: dot.right
                    right: parent.right
                    leftMargin: Theme.paddingMedium
                    rightMargin: Theme.horizontalPageMargin
                    verticalCenter: parent.verticalCenter
                }
                spacing: Theme.paddingSmall / 2

                Label {
                    width: parent.width
                    text: modelData.title
                    color: delegate.highlighted ? Theme.highlightColor : Theme.primaryColor
                    truncationMode: TruncationMode.Fade
                }
                Label {
                    width: parent.width
                    text: modelData.directory + " · " + modelData.updatedText
                          + (modelData.running ? " · " + qsTr("en cours") : "")
                    font.pixelSize: Theme.fontSizeExtraSmall
                    color: Theme.secondaryColor
                    truncationMode: TruncationMode.Fade
                }
            }

            menu: ContextMenu {
                MenuItem {
                    text: modelData.open ? qsTr("Fermer l'onglet") : qsTr("Ouvrir en onglet")
                    onClicked: {
                        if (modelData.open)
                            controller.closeSession(modelData.id)
                        else
                            controller.openSession(modelData.id)
                    }
                }
            }
        }

        PullDownMenu {
            MenuItem { text: qsTr("Actualiser"); onClicked: controller.refresh() }
            MenuItem {
                text: qsTr("Nouvelle session")
                onClicked: pageStack.push(Qt.resolvedUrl("DirectoryPage.qml"))
            }
            MenuItem {
                text: qsTr("Hôtes")
                onClicked: pageStack.pop(null)
            }
            MenuItem {
                text: qsTr("Se déconnecter")
                onClicked: {
                    controller.disconnectHost()
                    pageStack.pop(null)
                }
            }
        }

        VerticalScrollDecorator { }

        ViewPlaceholder {
            enabled: controller.sessions.length === 0 && !controller.reconnecting
            text: controller.connected ? qsTr("Aucune session") : qsTr("Connexion en cours…")
            hintText: controller.errorText.length > 0 ? controller.errorText
                                                      : qsTr("Tirez vers le bas pour actualiser")
        }
    }
}
