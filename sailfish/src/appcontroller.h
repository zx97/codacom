#ifndef APPCONTROLLER_H
#define APPCONTROLLER_H

#include "opencodeapi.h"
#include "sshmanager.h"

#include <QHash>
#include <QJsonArray>
#include <QJsonObject>
#include <QObject>
#include <QSettings>
#include <QStringList>
#include <QTimer>
#include <QVariantList>
#include <QVariantMap>

/**
 * Glue between the QML UI, the SSH tunnel and the OpenCode API.
 *
 * Everything QML needs is exposed as properties: the host list, the sessions,
 * the messages of the current tab, pending permissions/forms, the directory
 * browser and the connection state.
 */
class AppController : public QObject
{
    Q_OBJECT

    Q_PROPERTY(int connectionState READ connectionState NOTIFY connectionStateChanged)
    Q_PROPERTY(bool connected READ connected NOTIFY connectionStateChanged)
    Q_PROPERTY(bool reconnecting READ reconnecting NOTIFY reconnectingChanged)
    Q_PROPERTY(QString statusText READ statusText NOTIFY statusTextChanged)
    Q_PROPERTY(QString errorText READ errorText NOTIFY errorTextChanged)

    Q_PROPERTY(QVariantList hosts READ hosts NOTIFY hostsChanged)
    Q_PROPERTY(QString hostTitle READ hostTitle NOTIFY hostTitleChanged)
    Q_PROPERTY(QString publicKey READ publicKey NOTIFY publicKeyChanged)
    Q_PROPERTY(QString keyPath READ keyPath NOTIFY publicKeyChanged)

    Q_PROPERTY(QVariantList sessions READ sessions NOTIFY sessionsChanged)
    Q_PROPERTY(QVariantList messages READ messages NOTIFY messagesChanged)
    Q_PROPERTY(QVariantList permissions READ permissions NOTIFY permissionsChanged)
    Q_PROPERTY(QVariantList forms READ forms NOTIFY formsChanged)
    Q_PROPERTY(QStringList openTabs READ openTabs NOTIFY tabsChanged)
    Q_PROPERTY(QString currentSessionId READ currentSessionId NOTIFY currentSessionChanged)
    Q_PROPERTY(QString currentSessionTitle READ currentSessionTitle NOTIFY currentSessionChanged)
    Q_PROPERTY(QString currentSessionDirectory READ currentSessionDirectory NOTIFY currentSessionChanged)
    Q_PROPERTY(QString currentAgent READ currentAgent NOTIFY currentSessionChanged)
    Q_PROPERTY(bool busy READ busy NOTIFY busyChanged)
    Q_PROPERTY(bool sending READ sending NOTIFY sendingChanged)
    Q_PROPERTY(QString activityText READ activityText NOTIFY activityChanged)
    // Photos are sent untouched by default; this restores the 1024 px downscale.
    Q_PROPERTY(bool resizePhotos READ resizePhotos WRITE setResizePhotos NOTIFY resizePhotosChanged)

    Q_PROPERTY(QString browsePath READ browsePath NOTIFY browseChanged)
    Q_PROPERTY(QVariantList browseEntries READ browseEntries NOTIFY browseChanged)

public:
    enum ConnectionState {
        Disconnected = 0,
        Connecting = 1,
        Connected = 2,
        Failed = 3,
    };
    Q_ENUM(ConnectionState)

    explicit AppController(QObject *parent = nullptr);

    int connectionState() const { return m_state; }
    bool connected() const { return m_state == Connected; }
    bool reconnecting() const { return m_reconnecting; }
    QString statusText() const { return m_statusText; }
    QString errorText() const { return m_errorText; }

    QVariantList hosts() const { return m_hosts; }
    QString hostTitle() const { return m_hostTitle; }
    QString publicKey() const { return m_publicKey; }
    QString keyPath() const { return m_keyPath; }

    QVariantList sessions() const { return m_sessions; }
    QVariantList messages() const { return m_messages.value(m_selected); }
    QVariantList permissions() const { return m_permissions; }
    QVariantList forms() const { return m_forms; }
    QStringList openTabs() const { return m_tabs; }
    QString currentSessionId() const { return m_selected; }
    QString currentSessionTitle() const { return sessionField(m_selected, QStringLiteral("title")); }
    QString currentSessionDirectory() const { return sessionField(m_selected, QStringLiteral("directory")); }
    QString currentAgent() const { return sessionField(m_selected, QStringLiteral("agent")); }
    bool busy() const { return m_active.contains(m_selected); }
    bool sending() const { return m_sending; }
    QString activityText() const { return m_activityText; }

    QString browsePath() const { return m_browsePath; }
    QVariantList browseEntries() const { return m_browseEntries; }

    void setAppActive(bool active);

public slots:
    void connectHost(int index);
    void disconnectHost();
    void reconnect();
    void refresh();
    void openSession(const QString &sessionId);
    void selectSession(const QString &sessionId);
    void closeSession(const QString &sessionId);
    void send(const QString &text, const QString &imagePath);
    void interrupt();
    void replyPermission(const QString &sessionId, const QString &requestId, const QString &decision);
    void replyForm(const QString &sessionId, const QString &formId, const QVariantMap &answers);
    void browse(const QString &path);
    void browseUp();
    void browseDefault();
    void createSession(const QString &path);
    void saveHost(const QVariantMap &host);
    void deleteHost(int index);
    void generateKeyFor(int index);
    void clearError();
    bool resizePhotos() const { return m_resizePhotos; }
    void setResizePhotos(bool enabled);
    Q_INVOKABLE void copyText(const QString &text);
    Q_INVOKABLE QString titleForSession(const QString &sessionId) const;
    Q_INVOKABLE QString licenseText() const;
    Q_INVOKABLE bool isAlignedDiagram(const QString &text) const;
    Q_INVOKABLE QVariantList textBlocks(const QString &text) const;

signals:
    void connectionStateChanged();
    void reconnectingChanged();
    void statusTextChanged();
    void errorTextChanged();
    void hostsChanged();
    void hostTitleChanged();
    void publicKeyChanged();
    void sessionsChanged();
    void messagesChanged();
    void permissionsChanged();
    void formsChanged();
    void tabsChanged();
    void currentSessionChanged();
    void busyChanged();
    void sendingChanged();
    void activityChanged();
    void resizePhotosChanged();
    void browseChanged();
    void toast(const QString &text);

private slots:
    void onInfo(const QJsonObject &info);
    void onSessions(const QJsonArray &sessions);
    void onActive(const QJsonArray &ids);
    void onMessages(const QString &sessionId, const QJsonArray &messages);
    void onPermissions(const QJsonArray &requests);
    void onForms(const QString &sessionId, const QJsonArray &forms);
    void onSessionCreated(const QJsonObject &session);
    void onDirectory(const QString &base, const QJsonArray &entries);
    void onLocation(const QString &directory);
    void onEvent(const QJsonObject &event);
    void onEventsStopped(const QString &reason);
    void onApiFailed(const QString &what, int status, const QString &message);
    void onPromptAccepted(const QString &sessionId);
    void onTunnelDied(const QString &reason);
    void flushRefresh();

private:
    void loadState();
    void persistTabs();
    void showStatus(const QString &text);
    void fail(const QString &message);
    void connectProfile(const QVariantMap &host, bool preserveUi);
    SshManager::Config sshConfig(const QVariantMap &host) const;
    QString sessionField(const QString &sessionId, const QString &field) const;
    QString sessionSideDirectory(const QString &sessionId) const;
    void scheduleRefresh();
    void reloadSelected();
    QVariantMap hostById(const QString &id) const;
    int hostIndex(const QString &id) const;
    static QVariantList convertSessions(const QJsonArray &sessions, const QStringList &active,
                                        const QStringList &tabs);
    static QVariantList convertMessages(const QJsonArray &messages);
    static QVariantMap convertMessage(const QJsonObject &message);
    static QVariantList convertParts(const QJsonArray &content);
    QString prepareImage(const QString &path, QString *error) const;

    QSettings m_settings;
    bool m_resizePhotos = false;
    SshManager m_ssh;
    OpenCodeApi m_api;
    QTimer m_refreshTimer;

    QVariantList m_hosts;
    QVariantList m_sessions;
    QJsonArray m_sessionsJson;
    QHash<QString, QVariantList> m_messages;
    QVariantList m_permissions;
    QVariantList m_forms;
    QStringList m_tabs;
    QStringList m_active;
    QString m_selected;
    QString m_hostTitle;
    QString m_publicKey;
    QString m_keyPath;
    QString m_statusText;
    QString m_activityText;
    QString m_errorText;
    QString m_browsePath;
    QVariantList m_browseEntries;
    QString m_currentHostId;
    QVariantMap m_currentHost;
    int m_state = Disconnected;
    bool m_reconnecting = false;
    bool m_sending = false;
    bool m_appActive = false;
    int m_streamFailures = 0;
    int m_infoCounter = 0;
    int m_connectSeq = 0;
};

#endif // APPCONTROLLER_H
