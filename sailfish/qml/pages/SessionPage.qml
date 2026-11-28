import QtQuick 2.6
import Sailfish.Silica 1.0
import Sailfish.Pickers 1.0
import "../components"

Page {
    id: page
    allowedOrientations: Orientation.All

    property string pendingImage: ""

    Connections {
        target: controller
        onBusyChanged: {
            if (controller.busy)
                messageList.positionViewAtEnd()
        }
        onActivityChanged: messageList.positionViewAtEnd()
        onCurrentSessionChanged: messageList.positionViewAtEnd()
    }

    Component {
        id: imagePicker

        ImagePickerPage {
            onSelectedContentPropertiesChanged: {
                if (selectedContentProperties && selectedContentProperties.filePath)
                    page.pendingImage = selectedContentProperties.filePath
            }
        }
    }

    PageHeader {
        id: header
        title: controller.currentSessionTitle
        description: controller.currentSessionDirectory
                     + (controller.currentAgent.length > 0 ? " · " + controller.currentAgent : "")
    }

    SilicaListView {
        id: sessionTabs
        visible: controller.openTabs.length > 1
        anchors {
            top: header.bottom
            left: parent.left
            right: parent.right
        }
        height: visible ? Theme.itemSizeSmall : 0
        orientation: ListView.Horizontal
        model: controller.openTabs

        delegate: BackgroundItem {
            width: Theme.itemSizeHuge
            height: sessionTabs.height
            highlighted: modelData === controller.currentSessionId

            Label {
                anchors {
                    left: parent.left
                    right: parent.right
                    leftMargin: Theme.paddingMedium
                    rightMargin: Theme.paddingMedium
                    verticalCenter: parent.verticalCenter
                }
                text: controller.titleForSession(modelData)
                font.pixelSize: Theme.fontSizeExtraSmall
                horizontalAlignment: Text.AlignHCenter
                truncationMode: TruncationMode.Fade
            }

            onClicked: controller.selectSession(modelData)
        }
    }

    ListView {
        id: messageList
        anchors {
            top: sessionTabs.visible ? sessionTabs.bottom : header.bottom
            left: parent.left
            right: parent.right
            bottom: composer.top
        }
        clip: true
        spacing: Theme.paddingMedium
        model: controller.messages

        delegate: MessageItem {
            width: messageList.width
            message: modelData
        }

        footer: Item {
            width: messageList.width
            height: controller.busy ? busyColumn.height + Theme.paddingLarge : 0

            Column {
                id: busyColumn
                x: Theme.horizontalPageMargin
                width: parent.width - 2 * Theme.horizontalPageMargin
                spacing: Theme.paddingSmall / 2

                BusyIndicator {
                    anchors.horizontalCenter: parent.horizontalCenter
                    size: BusyIndicatorSize.ExtraSmall
                    running: controller.busy
                }
                Label {
                    anchors.horizontalCenter: parent.horizontalCenter
                    text: controller.activityText.length > 0
                          ? controller.activityText : qsTr("opencode travaille…")
                    color: Theme.secondaryColor
                    font.family: "JetBrains Mono"
                    font.pixelSize: Theme.fontSizeExtraSmall
                    font.letterSpacing: 0
                }
            }
        }

        onCountChanged: positionViewAtEnd()
    }

    Column {
        id: composer
        anchors {
            left: parent.left
            right: parent.right
            bottom: parent.bottom
        }
        spacing: Theme.paddingSmall

        Column {
            id: statusBar
            visible: controller.sending
            width: composer.width
            spacing: Theme.paddingSmall / 2

            BusyIndicator {
                anchors.horizontalCenter: parent.horizontalCenter
                size: BusyIndicatorSize.ExtraSmall
                running: statusBar.visible
            }
            Label {
                anchors.horizontalCenter: parent.horizontalCenter
                text: qsTr("Envoi en cours…")
                color: Theme.secondaryColor
                font.pixelSize: Theme.fontSizeExtraSmall
            }
        }

        Repeater {
            model: controller.permissions
            delegate: Column {
                width: composer.width
                spacing: Theme.paddingSmall

                Label {
                    x: Theme.horizontalPageMargin
                    width: parent.width - 2 * Theme.horizontalPageMargin
                    text: qsTr("Autorisation : %1").arg(modelData.action)
                    color: Theme.highlightColor
                    font.pixelSize: Theme.fontSizeSmall
                }
                Row {
                    x: Theme.horizontalPageMargin
                    spacing: Theme.paddingSmall
                    Button {
                        text: qsTr("Une fois")
                        onClicked: controller.replyPermission(modelData.sessionID, modelData.id, "once")
                    }
                    Button {
                        text: qsTr("Toujours")
                        onClicked: controller.replyPermission(modelData.sessionID, modelData.id, "always")
                    }
                    Button {
                        text: qsTr("Refuser")
                        onClicked: controller.replyPermission(modelData.sessionID, modelData.id, "reject")
                    }
                }
            }
        }

        Repeater {
            model: controller.forms
            delegate: Button {
                x: Theme.horizontalPageMargin
                width: parent.width - 2 * Theme.horizontalPageMargin
                text: qsTr("Question : %1").arg(modelData.title || qsTr("formulaire"))
                onClicked: pageStack.push(Qt.resolvedUrl("FormPage.qml"), {
                    form: modelData,
                    sessionId: controller.currentSessionId
                })
            }
        }

        Label {
            visible: page.pendingImage.length > 0
            x: Theme.horizontalPageMargin
            text: qsTr("Photo prête à l'envoi")
            color: Theme.secondaryColor
            font.pixelSize: Theme.fontSizeExtraSmall
        }

        TextArea {
            id: input
            width: parent.width
            placeholderText: qsTr("Message pour opencode…")
        }

        Item {
            width: parent.width
            height: Theme.itemSizeSmall

            IconButton {
                id: attachButton
                anchors.left: parent.left
                icon.source: "image://theme/icon-m-camera"
                contentDescription: qsTr("Choisir une image")
                enabled: !controller.sending
                onClicked: pageStack.push(imagePicker)
            }

            IconButton {
                id: clearButton
                anchors.right: sendButton.left
                visible: page.pendingImage.length > 0
                icon.source: "image://theme/icon-m-clear"
                onClicked: page.pendingImage = ""
            }

            IconButton {
                id: sendButton
                anchors.right: parent.right
                icon.source: controller.busy ? "image://theme/icon-m-stop" : "image://theme/icon-m-send"
                contentDescription: controller.busy ? qsTr("Interrompre") : qsTr("Envoyer")
                enabled: !controller.sending
                         && (controller.busy || input.text.length > 0 || page.pendingImage.length > 0)
                onClicked: {
                    if (controller.busy) {
                        controller.interrupt()
                    } else {
                        controller.send(input.text, page.pendingImage)
                        input.text = ""
                        page.pendingImage = ""
                    }
                }
            }
        }
    }
}
