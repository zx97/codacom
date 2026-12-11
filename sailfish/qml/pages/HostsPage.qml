import QtQuick 2.6
import Sailfish.Silica 1.0

Page {
    id: page
    allowedOrientations: Orientation.All

    RemorsePopup { id: remorse }

    SilicaListView {
        id: list
        anchors.fill: parent
        model: controller.hosts

        header: PageHeader {
            title: "codacom"
            description: controller.connected ? controller.statusText
                                              : qsTr("Sessions OpenCode à distance")
        }

        delegate: ListItem {
            id: delegate
            contentHeight: Theme.itemSizeLarge
            width: list.width

            Column {
                anchors {
                    left: parent.left
                    right: parent.right
                    leftMargin: Theme.horizontalPageMargin
                    rightMargin: Theme.horizontalPageMargin
                    verticalCenter: parent.verticalCenter
                }
                spacing: Theme.paddingSmall / 2

                Label {
                    width: parent.width
                    text: modelData.name && modelData.name.length > 0 ? modelData.name : modelData.host
                    color: delegate.highlighted ? Theme.highlightColor : Theme.primaryColor
                    truncationMode: TruncationMode.Fade
                }
                Label {
                    width: parent.width
                    text: modelData.user + "@" + modelData.host + ":" + modelData.port
                    font.pixelSize: Theme.fontSizeExtraSmall
                    color: Theme.secondaryColor
                    truncationMode: TruncationMode.Fade
                }
            }

            onClicked: {
                controller.connectHost(index)
                pageStack.push(Qt.resolvedUrl("SessionsPage.qml"))
            }

            menu: ContextMenu {
                MenuItem {
                    text: qsTr("Modifier")
                    onClicked: pageStack.push(Qt.resolvedUrl("HostEditPage.qml"), { host: modelData })
                }
                MenuItem {
                    text: qsTr("Supprimer")
                    onClicked: remorse.execute(qsTr("Suppression de %1").arg(modelData.host), function() {
                        controller.deleteHost(index)
                    })
                }
            }
        }

        PullDownMenu {
            MenuItem {
                text: qsTr("Nouvel hôte")
                onClicked: pageStack.push(Qt.resolvedUrl("HostEditPage.qml"), {})
            }
            MenuItem {
                text: qsTr("Actualiser la clé")
                onClicked: controller.generateKeyFor(0)
            }
            MenuItem {
                text: (controller.resizePhotos ? "✓ " : "") + qsTr("Redimensionner les photos (1024 px)")
                onClicked: controller.resizePhotos = !controller.resizePhotos
            }
            MenuItem {
                text: qsTr("À propos")
                onClicked: pageStack.push(Qt.resolvedUrl("AboutPage.qml"))
            }
        }

        VerticalScrollDecorator { flickable: list }

        ViewPlaceholder {
            enabled: controller.hosts.length === 0
            text: qsTr("Aucun hôte configuré")
            hintText: qsTr("Ajoutez un ordinateur joignable en SSH ; l'app y trouvera le service opencode.")
        }
    }
}
