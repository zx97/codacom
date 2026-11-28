#ifndef OPENCODEAPI_H
#define OPENCODEAPI_H

#include "util.h"

#include <QHash>
#include <QJsonArray>
#include <QJsonObject>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#include <QObject>
#include <QUrl>

#include <functional>

/**
 * Minimal client for the OpenCode V2 HTTP API, reached through the SSH tunnel.
 *
 * The API is location-scoped: requests acting on a session send the session's
 * directory in `x-opencode-directory`, exactly like the official client.
 */
class OpenCodeApi : public QObject
{
    Q_OBJECT

public:
    struct PromptFile {
        QString uri;
        QString name;
    };

    explicit OpenCodeApi(QObject *parent = nullptr);

    void configure(const QString &baseUrl, const QString &password);
    void clear();
    bool isConfigured() const;

    void info();
    void sessions();
    void activeSessions();
    void messages(const QString &sessionId, const QString &directory);
    void prompt(const QString &sessionId, const QString &directory, const QString &text,
                const QList<PromptFile> &files);
    void interrupt(const QString &sessionId, const QString &directory);
    void permissions(const QString &directory);
    void replyPermission(const QString &sessionId, const QString &requestId, const QString &directory,
                         const QString &decision);
    void forms(const QString &sessionId, const QString &directory);
    void replyForm(const QString &sessionId, const QString &formId, const QString &directory,
                   const QJsonObject &answer);
    void createSession(const QString &directory);
    void listDirectory(const QString &path);
    void location();
    void deleteSession(const QString &sessionId, const QString &directory);

    void startEvents();
    void stopEvents();

signals:
    void infoReceived(const QJsonObject &info);
    void sessionsReceived(const QJsonArray &sessions);
    void activeReceived(const QJsonArray &ids);
    void messagesReceived(const QString &sessionId, const QJsonArray &messages);
    void permissionsReceived(const QJsonArray &requests);
    void formsReceived(const QString &sessionId, const QJsonArray &forms);
    void sessionCreated(const QJsonObject &session);
    void promptAccepted(const QString &sessionId);
    void directoryListed(const QString &base, const QJsonArray &entries);
    void locationReceived(const QString &directory);
    void eventReceived(const QJsonObject &event);
    void eventsStopped(const QString &reason);
    void failed(const QString &what, int status, const QString &message);

private:
    typedef std::function<void(const QJsonDocument &)> JsonHandler;

    QNetworkRequest request(const QString &path, const QMap<QString, QString> &query,
                            const QString &directory) const;
    QNetworkReply *getJson(const QString &path, const QMap<QString, QString> &query,
                           const QString &directory, const QString &what, JsonHandler handler);
    QNetworkReply *sendJson(const QString &verb, const QString &path, const QJsonObject &body,
                            const QString &directory, const QString &what, JsonHandler handler);
    void handleReply(QNetworkReply *reply, const QString &what, JsonHandler handler);
    void fail(const QString &what, QNetworkReply *reply);

    QNetworkAccessManager m_network;
    QUrl m_base;
    QString m_authorization;
    QNetworkReply *m_events = nullptr;
    QByteArray m_eventRemainder;
    SseParser m_parser;
};

#endif // OPENCODEAPI_H
