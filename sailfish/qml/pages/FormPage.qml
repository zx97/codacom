import QtQuick 2.6
import Sailfish.Silica 1.0

/**
 * Renders one pending OpenCode form ("question" tool) and submits
 * { "answer": { key: value } } through AppController::replyForm().
 */
Page {
    id: page

    property var form: ({})
    property string sessionId: ""
    property var answers: ({})

    function setAnswer(key, value) {
        var copy = {}
        for (var k in answers)
            copy[k] = answers[k]
        copy[key] = value
        answers = copy
    }

    /** Evaluates the `when` conditions of a field against the current answers. */
    function fieldVisible(field) {
        var conditions = field.when || []
        for (var i = 0; i < conditions.length; i++) {
            var condition = conditions[i]
            var current = answers[condition.key]
            var equal = ("" + current) === ("" + condition.value)
            if (condition.op === "neq" ? equal : !equal)
                return false
        }
        return true
    }

    function submit() {
        var list = form.fields || []
        for (var i = 0; i < list.length; i++) {
            var field = list[i]
            if (!field.required || field.hidden || !fieldVisible(field))
                continue
            var value = answers[field.key]
            var empty = value === undefined || value === null || ("" + value).length === 0
            if (Array.isArray(value) && value.length === 0)
                empty = true
            if (empty) {
                errorLabel.text = qsTr("« %1 » est obligatoire").arg(field.title || field.key)
                errorLabel.visible = true
                return
            }
        }
        controller.replyForm(page.sessionId, page.form.id, page.answers)
        pageStack.pop()
    }

    PageHeader {
        id: header
        title: qsTr("Question de l'agent")
        description: page.form.title || ""
    }

    SilicaFlickable {
        anchors {
            top: header.bottom
            left: parent.left
            right: parent.right
            bottom: replyBar.top
        }
        contentHeight: fields.height + Theme.paddingLarge

        Column {
            id: fields
            width: parent.width
            spacing: Theme.paddingMedium

            Repeater {
                model: page.form.fields || []

                delegate: Column {
                    id: fieldColumn
                    width: fields.width
                    visible: !modelData.hidden && page.fieldVisible(modelData)
                    spacing: Theme.paddingSmall

                    readonly property string fieldKey: modelData.key
                    readonly property string fieldType: modelData.type
                    property string choiceValue: (modelData.default !== undefined
                                                  && modelData.default !== null)
                                                 ? ("" + modelData.default) : ""
                    property var multiValues: (modelData.default !== undefined
                                               && modelData.default !== null
                                               && Array.isArray(modelData.default))
                                              ? modelData.default.slice() : []

                    Component.onCompleted: {
                        if (modelData.default === undefined || modelData.default === null)
                            return
                        if (fieldType === "boolean")
                            page.setAnswer(fieldKey, modelData.default === true)
                        else
                            page.setAnswer(fieldKey, modelData.default)
                    }

                    Label {
                        x: Theme.horizontalPageMargin
                        width: parent.width - 2 * Theme.horizontalPageMargin
                        text: (modelData.title || modelData.key) + (modelData.required ? " *" : "")
                        color: Theme.highlightColor
                        wrapMode: Text.Wrap
                    }

                    Label {
                        visible: (modelData.description || "").length > 0
                        x: Theme.horizontalPageMargin
                        width: parent.width - 2 * Theme.horizontalPageMargin
                        text: modelData.description || ""
                        color: Theme.secondaryColor
                        font.pixelSize: Theme.fontSizeExtraSmall
                        wrapMode: Text.Wrap
                    }

                    TextField {
                        id: textField
                        visible: fieldType === "string"
                                 && (!modelData.options || modelData.options.length === 0)
                        width: parent.width
                        placeholderText: modelData.placeholder || ""
                        text: (modelData.default !== undefined && modelData.default !== null)
                              ? ("" + modelData.default) : ""
                        onTextChanged: if (visible) page.setAnswer(fieldKey, text)
                    }

                    TextField {
                        id: numberField
                        visible: fieldType === "number" || fieldType === "integer"
                        width: parent.width
                        inputMethodHints: Qt.ImhFormattedNumbersOnly
                        text: (modelData.default !== undefined && modelData.default !== null)
                              ? ("" + modelData.default) : ""
                        onTextChanged: if (visible) {
                            var cleaned = text.replace(",", ".")
                            if (fieldType === "integer") {
                                var integer = parseInt(cleaned)
                                page.setAnswer(fieldKey, isNaN(integer) ? text : integer)
                            } else {
                                var number = parseFloat(cleaned)
                                page.setAnswer(fieldKey, isNaN(number) ? text : number)
                            }
                        }
                    }

                    TextSwitch {
                        visible: fieldType === "boolean"
                        text: modelData.title || modelData.key
                        checked: modelData.default === true
                        onCheckedChanged: page.setAnswer(fieldKey, checked)
                    }

                    Column {
                        visible: fieldType === "string"
                                 && modelData.options && modelData.options.length > 0
                        width: parent.width

                        Repeater {
                            model: modelData.options
                            delegate: TextSwitch {
                                text: modelData.label
                                automaticCheck: false
                                checked: fieldColumn.choiceValue === modelData.value
                                onClicked: {
                                    fieldColumn.choiceValue = modelData.value
                                    page.setAnswer(fieldColumn.fieldKey, modelData.value)
                                }
                            }
                        }
                    }

                    Column {
                        visible: fieldType === "multiselect"
                        width: parent.width

                        Repeater {
                            model: modelData.options || []
                            delegate: TextSwitch {
                                text: modelData.label
                                checked: fieldColumn.multiValues.indexOf(modelData.value) >= 0
                                onCheckedChanged: {
                                    var values = fieldColumn.multiValues.slice()
                                    var index = values.indexOf(modelData.value)
                                    if (checked && index < 0)
                                        values.push(modelData.value)
                                    if (!checked && index >= 0)
                                        values.splice(index, 1)
                                    fieldColumn.multiValues = values
                                    page.setAnswer(fieldColumn.fieldKey, values)
                                }
                            }
                        }
                    }

                    Row {
                        visible: fieldType === "external"
                        x: Theme.horizontalPageMargin
                        width: parent.width - 2 * Theme.horizontalPageMargin
                        spacing: Theme.paddingSmall

                        Label {
                            width: parent.width - openButton.width - Theme.paddingSmall
                            text: modelData.title || modelData.url || ""
                            wrapMode: Text.Wrap
                            font.pixelSize: Theme.fontSizeSmall
                        }
                        Button {
                            id: openButton
                            text: qsTr("Ouvrir")
                            onClicked: Qt.openUrlExternally(modelData.url)
                        }
                    }
                }
            }
        }
    }

    Column {
        id: replyBar
        anchors {
            left: parent.left
            right: parent.right
            bottom: parent.bottom
        }
        spacing: Theme.paddingSmall

        Label {
            id: errorLabel
            visible: false
            x: Theme.horizontalPageMargin
            width: parent.width - 2 * Theme.horizontalPageMargin
            color: Theme.highlightColor
            font.pixelSize: Theme.fontSizeSmall
            wrapMode: Text.Wrap
        }

        Button {
            anchors.horizontalCenter: parent.horizontalCenter
            text: qsTr("Répondre")
            onClicked: page.submit()
        }
    }
}
