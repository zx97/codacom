import QtQuick 2.6
import Sailfish.Silica 1.0

Page {
    id: page
    allowedOrientations: Orientation.All

    property var host: ({})

    function save() {
        controller.saveHost({
            id: page.host.id || "",
            name: nameField.text,
            host: hostField.text,
            port: parseInt(portField.text) || 22,
            user: userField.text,
            remotePort: parseInt(remotePortField.text) || 0,
            keyPath: page.host.keyPath || ""
        })
        pageStack.pop()
    }

    SilicaFlickable {
        anchors.fill: parent
        contentHeight: column.height + header.height

        Column {
            id: column
            width: parent.width

            PageHeader {
                id: header
                title: page.host.id ? qsTr("Modifier l'hôte") : qsTr("Nouvel hôte")
            }

            TextField {
                id: nameField
                width: parent.width
                label: qsTr("Nom (facultatif)")
                placeholderText: qsTr("mon-pc")
                text: page.host.name || ""
            }
            TextField {
                id: hostField
                width: parent.width
                label: qsTr("Hôte ou IP")
                inputMethodHints: Qt.ImhNoPredictiveText | Qt.ImhUrlCharactersOnly
                text: page.host.host || ""
            }
            TextField {
                id: portField
                width: parent.width
                label: qsTr("Port SSH")
                inputMethodHints: Qt.ImhDigitsOnly
                text: page.host.port ? String(page.host.port) : "22"
            }
            TextField {
                id: userField
                width: parent.width
                label: qsTr("Utilisateur SSH")
                inputMethodHints: Qt.ImhNoPredictiveText
                text: page.host.user || ""
            }

            SectionHeader { text: qsTr("Clé SSH de cet appareil") }

            Label {
                x: Theme.horizontalPageMargin
                width: parent.width - 2 * Theme.horizontalPageMargin
                wrapMode: Text.Wrap
                text: qsTr("Ajoutez cette ligne dans ~/.ssh/authorized_keys sur l'hôte :")
                color: Theme.secondaryColor
                font.pixelSize: Theme.fontSizeExtraSmall
            }
            Label {
                x: Theme.horizontalPageMargin
                width: parent.width - 2 * Theme.horizontalPageMargin
                wrapMode: Text.WrapAnywhere
                text: controller.publicKey.length > 0 ? controller.publicKey : qsTr("clé en cours de génération…")
                font.pixelSize: Theme.fontSizeExtraSmall
                color: Theme.highlightColor
            }
            Button {
                anchors.horizontalCenter: parent.horizontalCenter
                text: qsTr("Copier la clé publique")
                enabled: controller.publicKey.length > 0
                onClicked: controller.copyText(controller.publicKey)
            }
            Label {
                x: Theme.horizontalPageMargin
                width: parent.width - 2 * Theme.horizontalPageMargin
                wrapMode: Text.Wrap
                text: controller.keyPath
                font.pixelSize: Theme.fontSizeTiny
                color: Theme.secondaryColor
                truncationMode: TruncationMode.Fade
            }

            SectionHeader { text: qsTr("Service opencode") }

            TextField {
                id: remotePortField
                width: parent.width
                label: qsTr("Port (0 = découverte automatique)")
                inputMethodHints: Qt.ImhDigitsOnly
                text: page.host.remotePort ? String(page.host.remotePort) : "0"
            }

            Item { width: 1; height: Theme.paddingLarge }

            Button {
                anchors.horizontalCenter: parent.horizontalCenter
                text: qsTr("Enregistrer")
                enabled: hostField.text.length > 0 && userField.text.length > 0
                onClicked: page.save()
            }

            Item { width: 1; height: Theme.paddingLarge }
        }

        VerticalScrollDecorator { }
    }
}
