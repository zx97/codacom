import QtQuick 2.6
import Sailfish.Silica 1.0

Item {
    id: root
    property var message: ({})

    // Terminal look: bundled monospace with box-drawing glyphs, so diagrams
    // and tables keep their column alignment. Zero tracking for the same reason.
    readonly property string monoFamily: "JetBrains Mono"

    width: ListView.view ? ListView.view.width : 0
    height: column.height + Theme.paddingSmall

    /** Splits a text into plain and ```-fenced code segments. */
    function segments(text) {
        var out = []
        if (!text)
            return out
        var parts = text.split("```")
        for (var i = 0; i < parts.length; i++) {
            if (parts[i].length === 0)
                continue
            var value = parts[i]
            if ((i % 2) === 1) {
                var newline = value.indexOf("\n")
                if (newline >= 0)
                    value = value.substring(newline + 1)
            }
            out.push({ "text": value, "code": (i % 2) === 1 })
        }
        return out
    }

    Column {
        id: column
        x: Theme.horizontalPageMargin
        width: root.width - 2 * Theme.horizontalPageMargin
        spacing: Theme.paddingSmall

        Repeater {
            model: root.message.files || []

            delegate: Image {
                readonly property bool isImage: modelData.mime
                                                 && modelData.mime.indexOf("image/") === 0
                visible: isImage
                width: column.width
                height: Math.min(Theme.itemSizeHuge * 2, width * 0.75)
                source: isImage ? "data:" + modelData.mime + ";base64," + modelData.data : ""
                fillMode: Image.PreserveAspectFit
                asynchronous: true
                cache: false
            }
        }

        Item {
            width: column.width
            height: userBubble.height
            visible: root.message.type === "user" && (root.message.text || "").length > 0

            Rectangle {
                id: userBubble
                anchors.right: parent.right
                width: parent.width * 0.9
                height: userLabel.height + 2 * Theme.paddingMedium
                radius: Theme.paddingMedium
                color: Theme.rgba(Theme.highlightColor, 0.15)

                Label {
                    id: userLabel
                    x: Theme.paddingMedium
                    y: Theme.paddingMedium
                    width: parent.width - 2 * Theme.paddingMedium
                    text: root.message.text || ""
                    wrapMode: Text.Wrap
                    textFormat: Text.PlainText
                    font.family: root.monoFamily
                    font.pixelSize: Theme.fontSizeSmall
                    font.letterSpacing: 0
                }
            }
        }

        Repeater {
            model: root.message.type === "assistant" ? (root.message.parts || []) : []

            delegate: Column {
                width: column.width
                spacing: Theme.paddingSmall / 2

                Repeater {
                    model: modelData.type === "text" ? root.segments(modelData.text || "") : []

                    delegate: Item {
                        width: column.width
                        height: modelData.code ? codeBox.height : plainLabel.height

                        Label {
                            id: plainLabel
                            visible: !modelData.code
                            width: parent.width
                            text: modelData.text
                            wrapMode: Text.Wrap
                            textFormat: Text.PlainText
                            font.family: root.monoFamily
                            font.pixelSize: Theme.fontSizeSmall
                            font.letterSpacing: 0
                        }

                        Rectangle {
                            id: codeBox
                            visible: modelData.code
                            width: parent.width
                            height: codeLabel.height + Theme.paddingSmall
                            radius: 4
                            color: Theme.rgba(Theme.primaryColor, 0.08)

                            Label {
                                id: codeLabel
                                x: Theme.paddingSmall
                                y: Theme.paddingSmall / 2
                                width: parent.width - 2 * Theme.paddingSmall
                                text: modelData.text
                                color: Theme.secondaryColor
                                textFormat: Text.PlainText
                                wrapMode: Text.WrapAnywhere
                                font.family: root.monoFamily
                                font.pixelSize: Theme.fontSizeExtraSmall
                                font.letterSpacing: 0
                            }
                        }
                    }
                }

                Column {
                    visible: modelData.type === "reasoning"
                    width: parent.width
                    spacing: Theme.paddingSmall / 4

                    Label {
                        text: qsTr("Réflexion")
                        color: Theme.highlightColor
                        font.family: root.monoFamily
                        font.pixelSize: Theme.fontSizeExtraSmall
                        font.letterSpacing: 0
                    }
                    Label {
                        width: parent.width
                        text: modelData.text || ""
                        wrapMode: Text.Wrap
                        textFormat: Text.PlainText
                        color: Theme.secondaryColor
                        maximumLineCount: 6
                        elide: Text.ElideRight
                        font.family: root.monoFamily
                        font.pixelSize: Theme.fontSizeExtraSmall
                        font.letterSpacing: 0
                    }
                }

                Row {
                    visible: modelData.type === "tool"
                    width: parent.width
                    spacing: Theme.paddingSmall

                    Label {
                        width: parent.width * 0.35
                        text: (modelData.name || qsTr("outil")) + " · " + (modelData.status || "")
                        color: Theme.highlightColor
                        truncationMode: TruncationMode.Fade
                        font.family: root.monoFamily
                        font.pixelSize: Theme.fontSizeExtraSmall
                        font.letterSpacing: 0
                    }
                    Label {
                        width: parent.width - parent.width * 0.35 - Theme.paddingSmall
                        text: modelData.summary || ""
                        color: Theme.secondaryColor
                        truncationMode: TruncationMode.Fade
                        font.family: root.monoFamily
                        font.pixelSize: Theme.fontSizeExtraSmall
                        font.letterSpacing: 0
                    }
                }
            }
        }

        Rectangle {
            visible: root.message.type === "shell"
            width: column.width
            height: shellLabel.height + Theme.paddingSmall
            radius: 4
            color: Theme.rgba(Theme.primaryColor, 0.08)

            Label {
                id: shellLabel
                x: Theme.paddingSmall
                y: Theme.paddingSmall / 2
                width: parent.width - 2 * Theme.paddingSmall
                text: "$ " + (root.message.command || "") + "\n" + (root.message.shellOutput || "")
                color: Theme.secondaryColor
                textFormat: Text.PlainText
                wrapMode: Text.WrapAnywhere
                maximumLineCount: 12
                elide: Text.ElideRight
                font.family: root.monoFamily
                font.pixelSize: Theme.fontSizeExtraSmall
                font.letterSpacing: 0
            }
        }

        Label {
            visible: root.message.type === "idle"
            width: parent.width
            horizontalAlignment: Text.AlignHCenter
            text: qsTr("— %1 —").arg(root.message.outcome || qsTr("terminé"))
            color: Theme.secondaryColor
            font.family: root.monoFamily
            font.pixelSize: Theme.fontSizeExtraSmall
            font.letterSpacing: 0
        }
    }
}
