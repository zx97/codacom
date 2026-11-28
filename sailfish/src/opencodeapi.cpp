#include "opencodeapi.h"

#include <QJsonDocument>
#include <QJsonValue>
#include <QNetworkRequest>
#include <QUrlQuery>

OpenCodeApi::OpenCodeApi(QObject *parent)
    : QObject(parent)
{
}

void OpenCodeApi::configure(const QString &baseUrl, const QString &password)
{
    m_base = QUrl(baseUrl);
    m_authorization = QStringLiteral("Basic ")
        + QString::fromLatin1((QStringLiteral("opencode:") + password).toUtf8().toBase64());
}

void OpenCodeApi::clear()
{
    stopEvents();
    m_base = QUrl();
    m_authorization.clear();
}

bool OpenCodeApi::isConfigured() const
{
    return m_base.isValid() && !m_authorization.isEmpty();
}

QNetworkRequest OpenCodeApi::request(const QString &path, const QMap<QString, QString> &query,
                                     const QString &directory) const
{
    QUrl url = m_base;
    url.setPath(path);
    if (!query.isEmpty()) {
        QUrlQuery q;
        for (auto it = query.constBegin(); it != query.constEnd(); ++it)
            q.addQueryItem(it.key(), it.value());
        url.setQuery(q);
    }

    QNetworkRequest req(url);
    req.setRawHeader("Authorization", m_authorization.toUtf8());
    req.setRawHeader("Accept", "application/json");
    if (!directory.isEmpty())
        req.setRawHeader("x-opencode-directory", util::encodeDirectory(directory).toUtf8());
    return req;
}

void OpenCodeApi::fail(const QString &what, QNetworkReply *reply)
{
    const QByteArray body = reply->readAll();
    QString message;
    const QJsonDocument document = QJsonDocument::fromJson(body);
    if (document.isObject())
        message = document.object().value(QStringLiteral("message")).toString();
    if (message.isEmpty())
        message = QString::fromUtf8(body).left(300);
    const int status = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
    emit failed(what, status, message.isEmpty() ? reply->errorString() : message);
}

void OpenCodeApi::handleReply(QNetworkReply *reply, const QString &what, JsonHandler handler)
{
    connect(reply, &QNetworkReply::finished, this, [this, reply, what, handler]() {
        reply->deleteLater();
        const int status = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray body = reply->readAll();
        if (status < 200 || status >= 300) {
            QString message;
            const QJsonDocument document = QJsonDocument::fromJson(body);
            if (document.isObject())
                message = document.object().value(QStringLiteral("message")).toString();
            if (message.isEmpty())
                message = QString::fromUtf8(body).left(300);
            emit failed(what, status, message.isEmpty() ? reply->errorString() : message);
            return;
        }
        if (handler)
            handler(QJsonDocument::fromJson(body));
    });
}

QNetworkReply *OpenCodeApi::getJson(const QString &path, const QMap<QString, QString> &query,
                                    const QString &directory, const QString &what, JsonHandler handler)
{
    if (!isConfigured())
        return nullptr;
    QNetworkReply *reply = m_network.get(request(path, query, directory));
    handleReply(reply, what, handler);
    return reply;
}

QNetworkReply *OpenCodeApi::sendJson(const QString &verb, const QString &path, const QJsonObject &body,
                                     const QString &directory, const QString &what, JsonHandler handler)
{
    if (!isConfigured())
        return nullptr;
    const QNetworkRequest req = request(path, {}, directory);
    const QByteArray payload = QJsonDocument(body).toJson(QJsonDocument::Compact);
    QNetworkReply *reply = nullptr;
    if (verb == QLatin1String("POST")) {
        QNetworkRequest post = req;
        post.setHeader(QNetworkRequest::ContentTypeHeader, QStringLiteral("application/json"));
        reply = m_network.post(post, payload);
    } else if (verb == QLatin1String("DELETE")) {
        reply = m_network.deleteResource(req);
    } else {
        return nullptr;
    }
    handleReply(reply, what, handler);
    return reply;
}

void OpenCodeApi::info()
{
    getJson(QStringLiteral("/api/info"), {}, {}, QStringLiteral("info"), [this](const QJsonDocument &doc) {
        emit infoReceived(doc.object());
    });
}

void OpenCodeApi::sessions()
{
    const QMap<QString, QString> query{
        {QStringLiteral("limit"), QStringLiteral("60")},
        {QStringLiteral("order"), QStringLiteral("desc")},
        {QStringLiteral("parentID"), QStringLiteral("null")},
    };
    getJson(QStringLiteral("/api/session"), query, {}, QStringLiteral("sessions"), [this](const QJsonDocument &doc) {
        QJsonArray array = doc.object().value(QStringLiteral("data")).toArray();
        QJsonArray roots;
        for (const QJsonValue &value : array) {
            const QJsonObject session = value.toObject();
            if (util::isRootSession(session))
                roots.append(session);
        }
        emit sessionsReceived(roots);
    });
}

void OpenCodeApi::activeSessions()
{
    getJson(QStringLiteral("/api/session/active"), {}, {}, QStringLiteral("active"), [this](const QJsonDocument &doc) {
        QJsonArray ids;
        const QJsonObject data = doc.object().value(QStringLiteral("data")).toObject();
        for (auto it = data.constBegin(); it != data.constEnd(); ++it)
            ids.append(it.key());
        emit activeReceived(ids);
    });
}

void OpenCodeApi::messages(const QString &sessionId, const QString &directory)
{
    const QMap<QString, QString> query{
        {QStringLiteral("limit"), QStringLiteral("40")},
        {QStringLiteral("order"), QStringLiteral("desc")},
    };
    getJson(QStringLiteral("/api/session/") + sessionId + QStringLiteral("/message"), query, directory,
            QStringLiteral("messages"), [this, sessionId](const QJsonDocument &doc) {
                QJsonArray descending = doc.object().value(QStringLiteral("data")).toArray();
                QJsonArray ascending;
                for (int i = descending.size() - 1; i >= 0; --i)
                    ascending.append(descending.at(i));
                emit messagesReceived(sessionId, ascending);
            });
}

void OpenCodeApi::prompt(const QString &sessionId, const QString &directory, const QString &text,
                         const QList<PromptFile> &files)
{
    QJsonObject body;
    body.insert(QStringLiteral("text"), text);
    if (!files.isEmpty()) {
        QJsonArray array;
        for (const PromptFile &file : files) {
            QJsonObject object;
            object.insert(QStringLiteral("uri"), file.uri);
            if (!file.name.isEmpty())
                object.insert(QStringLiteral("name"), file.name);
            array.append(object);
        }
        body.insert(QStringLiteral("files"), array);
    }
    sendJson(QStringLiteral("POST"), QStringLiteral("/api/session/") + sessionId + QStringLiteral("/prompt"),
             body, directory, QStringLiteral("prompt"), [this, sessionId](const QJsonDocument &) {
                 emit promptAccepted(sessionId);
             });
}

void OpenCodeApi::interrupt(const QString &sessionId, const QString &directory)
{
    sendJson(QStringLiteral("POST"), QStringLiteral("/api/session/") + sessionId + QStringLiteral("/interrupt"),
             QJsonObject(), directory, QStringLiteral("interrupt"), nullptr);
}

void OpenCodeApi::permissions(const QString &directory)
{
    const QMap<QString, QString> query{{QStringLiteral("location[directory]"), directory}};
    getJson(QStringLiteral("/api/permission/request"), query, {}, QStringLiteral("permissions"),
            [this](const QJsonDocument &doc) {
                emit permissionsReceived(doc.object().value(QStringLiteral("data")).toArray());
            });
}

void OpenCodeApi::replyPermission(const QString &sessionId, const QString &requestId,
                                  const QString &directory, const QString &decision)
{
    QJsonObject body;
    body.insert(QStringLiteral("decision"), decision);
    sendJson(QStringLiteral("POST"),
             QStringLiteral("/api/session/") + sessionId + QStringLiteral("/permission/")
                 + requestId + QStringLiteral("/reply"),
             body, directory, QStringLiteral("permission-reply"), nullptr);
}

void OpenCodeApi::forms(const QString &sessionId, const QString &directory)
{
    getJson(QStringLiteral("/api/session/") + sessionId + QStringLiteral("/form"), {}, directory,
            QStringLiteral("forms"), [this, sessionId](const QJsonDocument &doc) {
                emit formsReceived(sessionId, doc.object().value(QStringLiteral("data")).toArray());
            });
}

void OpenCodeApi::replyForm(const QString &sessionId, const QString &formId, const QString &directory,
                            const QJsonObject &answer)
{
    QJsonObject body;
    body.insert(QStringLiteral("answer"), answer);
    sendJson(QStringLiteral("POST"),
             QStringLiteral("/api/session/") + sessionId + QStringLiteral("/form/")
                 + formId + QStringLiteral("/reply"),
             body, directory, QStringLiteral("form-reply"), nullptr);
}

void OpenCodeApi::createSession(const QString &directory)
{
    QJsonObject location;
    location.insert(QStringLiteral("directory"), directory);
    QJsonObject body;
    body.insert(QStringLiteral("location"), location);
    sendJson(QStringLiteral("POST"), QStringLiteral("/api/session"), body, {}, QStringLiteral("session-create"),
             [this](const QJsonDocument &doc) {
                 emit sessionCreated(doc.object().value(QStringLiteral("data")).toObject());
             });
}

void OpenCodeApi::deleteSession(const QString &sessionId, const QString &directory)
{
    sendJson(QStringLiteral("DELETE"), QStringLiteral("/api/session/") + sessionId, QJsonObject(), directory,
             QStringLiteral("session-delete"), nullptr);
}

void OpenCodeApi::listDirectory(const QString &path)
{
    const QMap<QString, QString> query{{QStringLiteral("path"), path}};
    getJson(QStringLiteral("/api/fs/list"), query, {}, QStringLiteral("fs-list"), [this, path](const QJsonDocument &doc) {
        const QString base = doc.object()
                                 .value(QStringLiteral("location")).toObject()
                                 .value(QStringLiteral("directory")).toString();
        emit directoryListed(base.isEmpty() ? path : base,
                             doc.object().value(QStringLiteral("data")).toArray());
    });
}

void OpenCodeApi::location()
{
    getJson(QStringLiteral("/api/location"), {}, {}, QStringLiteral("location"), [this](const QJsonDocument &doc) {
        emit locationReceived(doc.object().value(QStringLiteral("directory")).toString());
    });
}

void OpenCodeApi::startEvents()
{
    stopEvents();
    if (!isConfigured())
        return;

    QNetworkRequest req = request(QStringLiteral("/api/event"), {}, {});
    req.setRawHeader("Accept", "text/event-stream");
    m_eventRemainder.clear();
    m_parser.reset();

    m_events = m_network.get(req);
    connect(m_events, &QNetworkReply::readyRead, this, [this]() {
        if (!m_events)
            return;
        m_eventRemainder.append(m_events->readAll());
        int newline = m_eventRemainder.indexOf('\n');
        while (newline >= 0) {
            const QByteArray line = m_eventRemainder.left(newline);
            m_eventRemainder.remove(0, newline + 1);
            const QList<QByteArray> payloads = m_parser.feed(line);
            for (const QByteArray &payload : payloads) {
                const QJsonDocument doc = QJsonDocument::fromJson(payload);
                if (doc.isObject())
                    emit eventReceived(doc.object());
            }
            newline = m_eventRemainder.indexOf('\n');
        }
    });
    connect(m_events, &QNetworkReply::finished, this, [this]() {
        if (!m_events)
            return;
        const int status = m_events->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QString reason = status >= 400
            ? QStringLiteral("HTTP %1").arg(status)
            : m_events->errorString();
        m_events->deleteLater();
        m_events = nullptr;
        emit eventsStopped(reason);
    });
}

void OpenCodeApi::stopEvents()
{
    if (!m_events)
        return;
    QNetworkReply *reply = m_events;
    m_events = nullptr;
    reply->disconnect(this);
    reply->abort();
    reply->deleteLater();
}
