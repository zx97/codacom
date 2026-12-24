#include "appcontroller.h"
#include "notifier.h"
#include "util.h"

#include <QCoreApplication>
#include <QDateTime>
#include <QFile>
#include <QFileInfo>
#include <algorithm>
#include <QClipboard>
#include <QDir>
#include <QGuiApplication>
#include <QFile>
#include <QImage>
#include <QJsonDocument>
#include <QJsonValue>
#include <QProcess>
#include <QStandardPaths>
#include <QUuid>

namespace {
const int kRefreshDebounceMs = 600;
const int kPingTimeoutMs = 5000;
}

AppController::AppController(QObject *parent)
    : QObject(parent)
    , m_settings(QSettings::IniFormat, QSettings::UserScope,
                 QCoreApplication::organizationName(), QCoreApplication::applicationName())
    , m_ssh(this)
    , m_api(this)
{
    m_refreshTimer.setSingleShot(true);
    m_refreshTimer.setInterval(kRefreshDebounceMs);
    connect(&m_refreshTimer, &QTimer::timeout, this, &AppController::flushRefresh);

    connect(&m_ssh, &SshManager::tunnelDied, this, &AppController::onTunnelDied);

    // Never leave the `ssh -N -L` tunnel behind when the app quits.
    m_resizePhotos = m_settings.value(QStringLiteral("photos/resize"), false).toBool();

    connect(QCoreApplication::instance(), &QCoreApplication::aboutToQuit, this, [this]() {
        m_api.stopEvents();
        m_ssh.stopTunnel();
    });

    connect(&m_api, &OpenCodeApi::infoReceived, this, &AppController::onInfo);
    connect(&m_api, &OpenCodeApi::sessionsReceived, this, &AppController::onSessions);
    connect(&m_api, &OpenCodeApi::activeReceived, this, &AppController::onActive);
    connect(&m_api, &OpenCodeApi::messagesReceived, this, &AppController::onMessages);
    connect(&m_api, &OpenCodeApi::permissionsReceived, this, &AppController::onPermissions);
    connect(&m_api, &OpenCodeApi::formsReceived, this, &AppController::onForms);
    connect(&m_api, &OpenCodeApi::sessionCreated, this, &AppController::onSessionCreated);
    connect(&m_api, &OpenCodeApi::directoryListed, this, &AppController::onDirectory);
    connect(&m_api, &OpenCodeApi::locationReceived, this, &AppController::onLocation);
    connect(&m_api, &OpenCodeApi::eventReceived, this, &AppController::onEvent);
    connect(&m_api, &OpenCodeApi::eventsStopped, this, &AppController::onEventsStopped);
    connect(&m_api, &OpenCodeApi::failed, this, &AppController::onApiFailed);
    connect(&m_api, &OpenCodeApi::promptAccepted, this, &AppController::onPromptAccepted);

    loadState();
}

// --------------------------------------------------------------------- state

void AppController::loadState()
{
    const QString dataDir = QStandardPaths::writableLocation(QStandardPaths::AppDataLocation);
    QDir().mkpath(dataDir + QStringLiteral("/ssh"));
    m_keyPath = dataDir + QStringLiteral("/ssh/id_ed25519");

    const QByteArray raw = m_settings.value(QStringLiteral("hosts")).toByteArray();
    const QJsonDocument document = QJsonDocument::fromJson(raw);
    m_hosts.clear();
    if (document.isArray()) {
        const QJsonArray array = document.array();
        for (const QJsonValue &value : array)
            m_hosts.append(value.toObject().toVariantMap());
    }
    emit hostsChanged();

    const QString lastId = m_settings.value(QStringLiteral("lastHost")).toString();
    const int index = hostIndex(lastId);
    if (index >= 0) {
        const QVariantMap host = m_hosts.at(index).toMap();
        const QByteArray tabsRaw =
            m_settings.value(QStringLiteral("tabs/") + host.value(QStringLiteral("id")).toString()).toByteArray();
        const QJsonDocument tabsDoc = QJsonDocument::fromJson(tabsRaw);
        if (tabsDoc.isObject() && !tabsDoc.object().value(QStringLiteral("tabs")).toArray().isEmpty()) {
            QTimer::singleShot(0, this, [this, index]() { connectHost(index); });
        }
    }

    // Always have a key ready: the user needs its public half before the first
    // connection, to authorise it on the host.
    generateKeyFor(0);
}

QVariantMap AppController::hostById(const QString &id) const
{
    for (const QVariant &value : m_hosts) {
        const QVariantMap host = value.toMap();
        if (host.value(QStringLiteral("id")).toString() == id)
            return host;
    }
    return QVariantMap();
}

int AppController::hostIndex(const QString &id) const
{
    if (id.isEmpty())
        return -1;
    for (int i = 0; i < m_hosts.size(); ++i) {
        if (m_hosts.at(i).toMap().value(QStringLiteral("id")).toString() == id)
            return i;
    }
    return -1;
}

void AppController::persistTabs()
{
    if (m_currentHostId.isEmpty())
        return;
    QJsonObject object;
    QJsonArray tabs;
    for (const QString &tab : m_tabs)
        tabs.append(tab);
    object.insert(QStringLiteral("tabs"), tabs);
    object.insert(QStringLiteral("selected"), m_selected);
    m_settings.setValue(QStringLiteral("tabs/") + m_currentHostId,
                        QJsonDocument(object).toJson(QJsonDocument::Compact));
    m_settings.sync();
}

void AppController::showStatus(const QString &text)
{
    m_statusText = text;
    emit statusTextChanged();
}

void AppController::fail(const QString &message)
{
    m_api.stopEvents();
    m_api.clear();
    m_ssh.stopTunnel();
    m_state = Failed;
    m_reconnecting = false;
    m_errorText = message;
    emit errorTextChanged();
    emit connectionStateChanged();
    emit reconnectingChanged();
}

void AppController::setResizePhotos(bool enabled)
{
    if (m_resizePhotos == enabled)
        return;
    m_resizePhotos = enabled;
    m_settings.setValue(QStringLiteral("photos/resize"), enabled);
    m_settings.sync();
    emit resizePhotosChanged();
}

void AppController::clearError()
{
    if (m_errorText.isEmpty())
        return;
    m_errorText.clear();
    emit errorTextChanged();
}

void AppController::copyText(const QString &text)
{
    QGuiApplication::clipboard()->setText(text);
}

QString AppController::licenseText() const
{
    QFile file(QStringLiteral(":/LICENSE"));
    if (!file.open(QIODevice::ReadOnly | QIODevice::Text))
        return QStringLiteral("Licence indisponible dans ce binaire.");
    return QString::fromUtf8(file.readAll());
}

bool AppController::isAlignedDiagram(const QString &text) const
{
    return util::isAlignedDiagram(text);
}

QVariantList AppController::textBlocks(const QString &text) const
{
    QVariantList blocks;
    const QList<util::TextBlock> parsed = util::splitTextBlocks(text);
    for (const util::TextBlock &block : parsed) {
        QVariantMap map;
        map.insert(QStringLiteral("text"), block.text);
        map.insert(QStringLiteral("kind"), block.diagram ? QStringLiteral("diagram")
                                           : block.code ? QStringLiteral("code")
                                                        : QStringLiteral("text"));
        blocks.append(map);
    }
    return blocks;
}

QString AppController::titleForSession(const QString &sessionId) const
{
    const QString title = sessionField(sessionId, QStringLiteral("title"));
    return title.isEmpty() ? sessionId : title;
}

// ------------------------------------------------------------------- connect

SshManager::Config AppController::sshConfig(const QVariantMap &host) const
{
    SshManager::Config config;
    config.host = host.value(QStringLiteral("host")).toString();
    config.port = host.value(QStringLiteral("port"), 22).toInt();
    config.user = host.value(QStringLiteral("user")).toString();
    QString key = host.value(QStringLiteral("keyPath")).toString();
    if (key.isEmpty())
        key = m_keyPath;
    config.keyPath = key;
    const QString dataDir = QStandardPaths::writableLocation(QStandardPaths::AppDataLocation);
    config.knownHostsPath = dataDir + QStringLiteral("/ssh/known_hosts");
    return config;
}

void AppController::connectHost(int index)
{
    if (index < 0 || index >= m_hosts.size())
        return;
    connectProfile(m_hosts.at(index).toMap(), false);
}

void AppController::connectProfile(const QVariantMap &host, bool preserveUi)
{
    m_api.stopEvents();
    m_api.clear();
    m_ssh.stopTunnel();

    m_currentHost = host;
    m_currentHostId = host.value(QStringLiteral("id")).toString();
    m_reconnecting = preserveUi && m_state == Connected;
    m_state = Connecting;
    m_errorText.clear();
    emit errorTextChanged();
    emit connectionStateChanged();
    emit reconnectingChanged();

    m_settings.setValue(QStringLiteral("lastHost"), m_currentHostId);
    m_settings.sync();

    const int sequence = ++m_connectSeq;

    QString error;
    showStatus(tr("Préparation de la clé SSH…"));
    m_publicKey = SshManager::ensureKey(sshConfig(host).keyPath, &error);
    emit publicKeyChanged();
    if (m_publicKey.isEmpty()) {
        fail(error.isEmpty() ? tr("Clé SSH indisponible") : error);
        return;
    }

    showStatus(tr("Recherche du service opencode sur %1…").arg(host.value(QStringLiteral("host")).toString()));

    auto *process = new QProcess(this);
    const SshManager::Config config = sshConfig(host);
    QStringList args;
    args << QStringLiteral("-F") << QStringLiteral("/dev/null")
         << QStringLiteral("-p") << QString::number(config.port)
         << QStringLiteral("-i") << config.keyPath
         << QStringLiteral("-o") << QStringLiteral("IdentitiesOnly=yes")
         << QStringLiteral("-o") << QStringLiteral("BatchMode=yes")
         << QStringLiteral("-o") << QStringLiteral("StrictHostKeyChecking=accept-new")
         << QStringLiteral("-o") << QStringLiteral("UserKnownHostsFile=") + config.knownHostsPath
         << QStringLiteral("-o") << QStringLiteral("ConnectTimeout=6")
         << QStringLiteral("-o") << QStringLiteral("LogLevel=ERROR")
         << config.user + QLatin1Char('@') + config.host
         << util::discoveryScript();
    process->setProgram(QStringLiteral("ssh"));
    process->setArguments(args);

    QTimer::singleShot(20000, process, [process]() {
        if (process->state() != QProcess::NotRunning) {
            process->kill();
        }
    });

    connect(process, static_cast<void (QProcess::*)(int, QProcess::ExitStatus)>(&QProcess::finished), this,
            [this, process, host, sequence](int code, QProcess::ExitStatus) {
                process->deleteLater();
                if (sequence != m_connectSeq || m_state != Connecting)
                    return;
                const QByteArray out = process->readAllStandardOutput();
                const QByteArray err = process->readAllStandardError();
                if (code != 0) {
                    fail(tr("Échec de la connexion SSH (%1) : %2")
                             .arg(code)
                             .arg(QString::fromUtf8(err).trimmed().left(300)));
                    return;
                }

                const QHash<QString, QString> values = util::parseKeyValues(QString::fromUtf8(out));
                QString password = host.value(QStringLiteral("opencodePassword")).toString();
                if (password.isEmpty())
                    password = values.value(QStringLiteral("password"));
                int remotePort = host.value(QStringLiteral("remotePort")).toInt();
                if (remotePort <= 0)
                    remotePort = util::parsePort(values.value(QStringLiteral("url")));
                if (password.isEmpty() || remotePort <= 0) {
                    QString detail = values.value(QStringLiteral("error"));
                    if (detail.isEmpty())
                        detail = tr("port ou mot de passe introuvables");
                    fail(tr("Service opencode introuvable : %1").arg(detail));
                    return;
                }

                showStatus(tr("Ouverture du tunnel SSH…"));
                int localPort = 0;
                QString tunnelError;
                if (!m_ssh.startTunnel(sshConfig(host), remotePort, &localPort, &tunnelError)) {
                    fail(tunnelError);
                    return;
                }

                m_api.configure(QStringLiteral("http://127.0.0.1:%1").arg(localPort), password);
                showStatus(tr("Connexion au service opencode…"));
                m_api.info();
            });
    process->start();
}

void AppController::onInfo(const QJsonObject &info)
{
    ++m_infoCounter;
    const bool wasConnected = m_state == Connected;
    m_state = Connected;
    m_reconnecting = false;
    m_streamFailures = 0;
    m_hostTitle = info.value(QStringLiteral("hostname")).toString();
    const QString version = info.value(QStringLiteral("version")).toString();
    showStatus(tr("opencode %1 · %2").arg(version, m_hostTitle));
    emit connectionStateChanged();
    emit reconnectingChanged();
    emit hostTitleChanged();

    if (!wasConnected) {
        const QByteArray raw =
            m_settings.value(QStringLiteral("tabs/") + m_currentHostId).toByteArray();
        const QJsonDocument document = QJsonDocument::fromJson(raw);
        if (document.isObject()) {
            const QJsonObject object = document.object();
            m_tabs.clear();
            const QJsonArray tabs = object.value(QStringLiteral("tabs")).toArray();
            for (const QJsonValue &value : tabs)
                m_tabs.append(value.toString());
            m_selected = object.value(QStringLiteral("selected")).toString();
            emit tabsChanged();
        }
        m_api.sessions();
        m_api.activeSessions();
        m_api.startEvents();
        if (!m_selected.isEmpty())
            reloadSelected();
    }
}

void AppController::disconnectHost()
{
    persistTabs();
    m_activityText.clear();
    emit activityChanged();
    m_api.stopEvents();
    m_api.clear();
    m_ssh.stopTunnel();
    m_tabs.clear();
    m_selected.clear();
    m_messages.clear();
    m_permissions.clear();
    m_forms.clear();
    m_state = Disconnected;
    m_reconnecting = false;
    showStatus(QString());
    emit connectionStateChanged();
    emit reconnectingChanged();
    emit tabsChanged();
    emit currentSessionChanged();
    emit messagesChanged();
    emit permissionsChanged();
    emit formsChanged();
}

void AppController::reconnect()
{
    if (m_currentHost.isEmpty())
        return;
    connectProfile(m_currentHost, true);
}

void AppController::setAppActive(bool active)
{
    m_appActive = active;
    if (!active)
        return;
    if (m_state != Connected) {
        if (m_state == Failed && !m_currentHost.isEmpty())
            reconnect();
        return;
    }
    // Verify the tunnel is still alive; reconnect when /api/info stays silent.
    const int before = m_infoCounter;
    m_api.info();
    QTimer::singleShot(kPingTimeoutMs, this, [this, before]() {
        if (m_state == Connected && m_infoCounter == before && !m_reconnecting)
            reconnect();
    });
}

// ------------------------------------------------------------------ refresh

void AppController::refresh()
{
    if (m_state != Connected)
        return;
    m_api.sessions();
    m_api.activeSessions();
    reloadSelected();
}

void AppController::scheduleRefresh()
{
    if (m_state != Connected)
        return;
    m_refreshTimer.start();
}

void AppController::flushRefresh()
{
    if (m_state != Connected)
        return;
    m_api.sessions();
    m_api.activeSessions();
    reloadSelected();
}

void AppController::reloadSelected()
{
    if (m_selected.isEmpty())
        return;
    const QString directory = currentSessionDirectory();
    m_api.messages(m_selected, directory);
    m_api.permissions(directory);
    m_api.forms(m_selected, directory);
}

void AppController::onSessions(const QJsonArray &sessions)
{
    m_sessionsJson = sessions;
    m_sessions = convertSessions(sessions, m_active, m_tabs);

    QStringList known;
    for (const QVariant &value : m_sessions) {
        const QVariantMap session = value.toMap();
        const QString id = session.value(QStringLiteral("id")).toString();
        if (m_tabs.contains(id))
            known.append(id);
    }

    if (known.size() != m_tabs.size()) {
        m_tabs = known;
        if (!m_tabs.contains(m_selected))
            m_selected = m_tabs.isEmpty() ? QString() : m_tabs.last();
        persistTabs();
        emit tabsChanged();
        emit currentSessionChanged();
    }

    emit sessionsChanged();
}

void AppController::onActive(const QJsonArray &ids)
{
    m_active.clear();
    for (const QJsonValue &value : ids)
        m_active.append(value.toString());
    m_sessions = convertSessions(m_sessionsJson, m_active, m_tabs);
    emit sessionsChanged();
    emit busyChanged();
}

void AppController::onMessages(const QString &sessionId, const QJsonArray &messages)
{
    m_messages.insert(sessionId, convertMessages(messages));
    if (sessionId == m_selected)
        emit messagesChanged();
}

void AppController::onPermissions(const QJsonArray &requests)
{
    m_permissions.clear();
    for (const QJsonValue &value : requests) {
        const QJsonObject request = value.toObject();
        QVariantMap map;
        map.insert(QStringLiteral("id"), request.value(QStringLiteral("id")).toString());
        map.insert(QStringLiteral("sessionID"), request.value(QStringLiteral("sessionID")).toString());
        map.insert(QStringLiteral("action"), request.value(QStringLiteral("action")).toString());
        QStringList resources;
        const QJsonArray array = request.value(QStringLiteral("resources")).toArray();
        for (const QJsonValue &resource : array)
            resources.append(resource.toString());
        map.insert(QStringLiteral("resources"), resources.join(QLatin1Char('\n')));
        const QString owner = map.value(QStringLiteral("sessionID")).toString();
        if (owner.isEmpty() || owner == m_selected)
            m_permissions.append(map);
    }
    emit permissionsChanged();
}

void AppController::onForms(const QString &sessionId, const QJsonArray &forms)
{
    if (sessionId != m_selected)
        return;
    m_forms.clear();
    for (const QJsonValue &value : forms) {
        const QJsonObject form = value.toObject();
        QVariantMap map;
        map.insert(QStringLiteral("id"), form.value(QStringLiteral("id")).toString());
        map.insert(QStringLiteral("sessionID"), form.value(QStringLiteral("sessionID")).toString());
        map.insert(QStringLiteral("title"), form.value(QStringLiteral("title")).toString());
        QVariantList fields;
        const QJsonArray array = form.value(QStringLiteral("fields")).toArray();
        for (const QJsonValue &fieldValue : array) {
            const QJsonObject field = fieldValue.toObject();
            QVariantMap fieldMap;
            fieldMap.insert(QStringLiteral("key"), field.value(QStringLiteral("key")).toString());
            fieldMap.insert(QStringLiteral("type"), field.value(QStringLiteral("type")).toString());
            fieldMap.insert(QStringLiteral("title"), field.value(QStringLiteral("title")).toString());
            fieldMap.insert(QStringLiteral("description"), field.value(QStringLiteral("description")).toString());
            fieldMap.insert(QStringLiteral("required"), field.value(QStringLiteral("required")).toBool());
            fieldMap.insert(QStringLiteral("hidden"), field.value(QStringLiteral("hidden")).toBool());
            fieldMap.insert(QStringLiteral("placeholder"), field.value(QStringLiteral("placeholder")).toString());
            fieldMap.insert(QStringLiteral("default"), field.value(QStringLiteral("default")).toVariant());
            QVariantList conditions;
            const QJsonArray whenArray = field.value(QStringLiteral("when")).toArray();
            for (const QJsonValue &conditionValue : whenArray) {
                const QJsonObject condition = conditionValue.toObject();
                QVariantMap conditionMap;
                conditionMap.insert(QStringLiteral("key"), condition.value(QStringLiteral("key")).toString());
                conditionMap.insert(QStringLiteral("op"), condition.value(QStringLiteral("op")).toString());
                conditionMap.insert(QStringLiteral("value"), condition.value(QStringLiteral("value")).toVariant());
                conditions.append(conditionMap);
            }
            fieldMap.insert(QStringLiteral("when"), conditions);
            QVariantList options;
            const QJsonArray optionsArray = field.value(QStringLiteral("options")).toArray();
            for (const QJsonValue &optionValue : optionsArray) {
                const QJsonObject option = optionValue.toObject();
                QVariantMap optionMap;
                optionMap.insert(QStringLiteral("value"), option.value(QStringLiteral("value")).toString());
                optionMap.insert(QStringLiteral("label"), option.value(QStringLiteral("label")).toString());
                options.append(optionMap);
            }
            fieldMap.insert(QStringLiteral("options"), options);
            fields.append(fieldMap);
        }
        map.insert(QStringLiteral("fields"), fields);
        m_forms.append(map);
    }
    emit formsChanged();
}

void AppController::onSessionCreated(const QJsonObject &session)
{
    const QString id = session.value(QStringLiteral("id")).toString();
    if (id.isEmpty())
        return;
    if (!m_tabs.contains(id))
        m_tabs.append(id);
    m_selected = id;
    persistTabs();
    emit tabsChanged();
    emit currentSessionChanged();
    m_api.sessions();
    reloadSelected();
}

void AppController::onDirectory(const QString &base, const QJsonArray &entries)
{
    QVariantList directories;
    for (const QJsonValue &value : entries) {
        const QJsonObject entry = value.toObject();
        if (entry.value(QStringLiteral("type")).toString() != QLatin1String("directory"))
            continue;
        const QString path = util::resolvePath(base, entry.value(QStringLiteral("path")).toString());
        QVariantMap item;
        item.insert(QStringLiteral("path"), path);
        item.insert(QStringLiteral("name"), path.section(QLatin1Char('/'), -1));
        directories.append(item);
    }
    std::sort(directories.begin(), directories.end(), [](const QVariant &a, const QVariant &b) {
        return a.toMap().value(QStringLiteral("path")).toString()
            < b.toMap().value(QStringLiteral("path")).toString();
    });
    m_browseEntries = directories;
    emit browseChanged();
}

void AppController::onLocation(const QString &directory)
{
    if (!directory.isEmpty())
        browse(directory);
}

// ------------------------------------------------------------------- events

void AppController::onEvent(const QJsonObject &event)
{
    const QString type = event.value(QStringLiteral("type")).toString();
    const QJsonObject data = event.value(QStringLiteral("data")).toObject();
    QString sessionId = data.value(QStringLiteral("sessionID")).toString();
    if (sessionId.isEmpty())
        sessionId = data.value(QStringLiteral("form")).toObject().value(QStringLiteral("sessionID")).toString();
    if (sessionId.isEmpty())
        sessionId = data.value(QStringLiteral("request")).toObject().value(QStringLiteral("sessionID")).toString();

    // Live "thinking" status, like the TUI transcript indicator.
    QString activity;
    if (type.startsWith(QLatin1String("session.reasoning."))) {
        activity = tr("Réflexion…");
    } else if (type.startsWith(QLatin1String("session.text."))) {
        activity = tr("Réponse…");
    } else if (type == QLatin1String("session.tool.called")
               || type.startsWith(QLatin1String("session.tool.input."))) {
        const QString name = data.value(QStringLiteral("name")).toString();
        activity = name.isEmpty() ? tr("Outil…") : tr("Outil : %1").arg(name);
    } else if (type == QLatin1String("session.step.started")) {
        activity = tr("Étape…");
    } else if (type.startsWith(QLatin1String("session.compaction."))) {
        activity = tr("Compactage…");
    } else if (type == QLatin1String("session.retry.scheduled")) {
        activity = tr("Nouvelle tentative…");
    } else if (type == QLatin1String("session.execution.succeeded")
               || type == QLatin1String("session.execution.failed")
               || type == QLatin1String("session.execution.interrupted")
               || type == QLatin1String("session.idle")) {
        activity.clear();
    }
    if ((sessionId.isEmpty() || sessionId == m_selected) && activity != m_activityText) {
        m_activityText = activity;
        emit activityChanged();
    }

    if (type == QLatin1String("session.execution.succeeded")
        || type == QLatin1String("session.execution.failed")
        || type == QLatin1String("session.execution.interrupted")) {
        if (!sessionId.isEmpty() && !(m_appActive && sessionId == m_selected)) {
            const QString title = sessionField(sessionId, QStringLiteral("title"));
            if (!title.isEmpty()) {
                const QString label = type == QLatin1String("session.execution.succeeded")
                    ? tr("Tour terminé")
                    : (type == QLatin1String("session.execution.failed") ? tr("Le tour a échoué")
                                                                       : tr("Tour interrompu"));
                Notifier::notify(label, title);
            }
        }
    } else if (type == QLatin1String("permission.asked")) {
        if (!sessionId.isEmpty() && !(m_appActive && sessionId == m_selected))
            Notifier::notify(tr("Autorisation demandée"), sessionField(sessionId, QStringLiteral("title")));
    } else if (type == QLatin1String("form.created")) {
        if (!sessionId.isEmpty() && !(m_appActive && sessionId == m_selected))
            Notifier::notify(tr("Question de l'agent"), sessionField(sessionId, QStringLiteral("title")));
    }

    scheduleRefresh();
}

void AppController::onEventsStopped(const QString &reason)
{
    if (m_state != Connected)
        return;
    ++m_streamFailures;
    if (m_streamFailures >= 3) {
        m_streamFailures = 0;
        if (m_appActive)
            reconnect();
        return;
    }
    scheduleRefresh();
    Q_UNUSED(reason)
}

void AppController::onTunnelDied(const QString &reason)
{
    if (m_state != Connected)
        return;
    if (m_appActive)
        reconnect();
    else
        fail(reason);
}

void AppController::onApiFailed(const QString &what, int status, const QString &message)
{
    if (what == QLatin1String("info")) {
        fail(tr("Le service opencode a refusé la connexion : %1 (HTTP %2)").arg(message).arg(status));
        return;
    }
    if (what == QLatin1String("prompt")) {
        m_sending = false;
        emit sendingChanged();
    }
    emit toast(tr("%1 : %2").arg(what, message));
}

void AppController::onPromptAccepted(const QString &sessionId)
{
    m_sending = false;
    emit sendingChanged();
    Q_UNUSED(sessionId)
    scheduleRefresh();
}

// --------------------------------------------------------------------- tabs

void AppController::openSession(const QString &sessionId)
{
    if (sessionId.isEmpty())
        return;
    if (!m_tabs.contains(sessionId))
        m_tabs.append(sessionId);
    m_selected = sessionId;
    persistTabs();
    emit tabsChanged();
    emit currentSessionChanged();
    emit messagesChanged();
    reloadSelected();
}

void AppController::selectSession(const QString &sessionId)
{
    openSession(sessionId);
}

void AppController::closeSession(const QString &sessionId)
{
    m_tabs.removeAll(sessionId);
    if (m_selected == sessionId)
        m_selected = m_tabs.isEmpty() ? QString() : m_tabs.last();
    persistTabs();
    emit tabsChanged();
    emit currentSessionChanged();
    emit messagesChanged();
    if (!m_selected.isEmpty())
        reloadSelected();
}

void AppController::send(const QString &text, const QString &imagePath)
{
    if (m_selected.isEmpty() || m_state != Connected)
        return;
    const QString trimmed = text.trimmed();
    if (trimmed.isEmpty() && imagePath.isEmpty())
        return;

    const QString directory = currentSessionDirectory();
    QList<OpenCodeApi::PromptFile> files;
    if (!imagePath.isEmpty()) {
        QString error;
        const QString prepared = prepareImage(imagePath, &error);
        if (prepared.isEmpty()) {
            emit toast(tr("Photo illisible : %1").arg(error));
            return;
        }
        QFile file(prepared);
        if (!file.open(QIODevice::ReadOnly)) {
            emit toast(tr("Photo illisible"));
            return;
        }
        const QByteArray data = file.readAll();
        file.close();
        if (prepared != imagePath)
            QFile::remove(prepared);

        QString name = QFileInfo(prepared).fileName();
        if (name.isEmpty())
            name = QStringLiteral("photo-%1.jpg").arg(QDateTime::currentMSecsSinceEpoch());
        QString remote;
        QString uploadError;
        if (!m_ssh.upload(sshConfig(m_currentHost), name, data, &remote, &uploadError)) {
            emit toast(uploadError);
            return;
        }
        files.append({QStringLiteral("file://") + remote, name});
    }

    m_sending = true;
    emit sendingChanged();
    m_api.prompt(m_selected, directory, trimmed, files);
}

QString AppController::prepareImage(const QString &path, QString *error) const
{
    if (!m_resizePhotos)
        return path;    // send the original file, untouched

    QImage image(path);
    if (image.isNull()) {
        if (error)
            *error = tr("format non reconnu");
        return QString();
    }
    if (image.width() > 1024 || image.height() > 1024)
        image = image.scaled(1024, 1024, Qt::KeepAspectRatio, Qt::SmoothTransformation);
    const QString target = QDir::tempPath()
        + QStringLiteral("/codacom-photo-%1.jpg").arg(QDateTime::currentMSecsSinceEpoch());
    if (!image.save(target, "JPEG", 78)) {
        if (error)
            *error = tr("compression impossible");
        return QString();
    }
    return target;
}

void AppController::interrupt()
{
    if (m_selected.isEmpty())
        return;
    m_api.interrupt(m_selected, currentSessionDirectory());
}

void AppController::replyPermission(const QString &sessionId, const QString &requestId, const QString &decision)
{
    const QString directory = sessionSideDirectory(sessionId);
    m_api.replyPermission(sessionId, requestId, directory, decision);
    QTimer::singleShot(300, this, &AppController::reloadSelected);
}

void AppController::replyForm(const QString &sessionId, const QString &formId, const QVariantMap &answers)
{
    QJsonObject answer = QJsonObject::fromVariantMap(answers);
    m_api.replyForm(sessionId, formId, sessionSideDirectory(sessionId), answer);
    QTimer::singleShot(300, this, &AppController::reloadSelected);
}

QString AppController::sessionSideDirectory(const QString &sessionId) const
{
    return sessionField(sessionId, QStringLiteral("directory"));
}

void AppController::browse(const QString &path)
{
    if (path.isEmpty())
        return;
    m_browsePath = path;
    emit browseChanged();
    m_api.listDirectory(path);
}

void AppController::browseUp()
{
    browse(util::parentPath(m_browsePath));
}

void AppController::browseDefault()
{
    const QString directory = currentSessionDirectory();
    if (!directory.isEmpty()) {
        browse(directory);
        return;
    }
    m_api.location();
}

void AppController::createSession(const QString &path)
{
    if (path.isEmpty())
        return;
    m_api.createSession(path);
}

void AppController::saveHost(const QVariantMap &host)
{
    QVariantMap copy = host;
    QString id = copy.value(QStringLiteral("id")).toString();
    if (id.isEmpty()) {
        // Qt 5.6 has no QUuid::WithoutBraces.
        id = QUuid::createUuid().toString();
        if (id.startsWith(QLatin1Char('{')) && id.endsWith(QLatin1Char('}')))
            id = id.mid(1, id.size() - 2);
        copy.insert(QStringLiteral("id"), id);
    }
    if (copy.value(QStringLiteral("keyPath")).toString().isEmpty())
        copy.insert(QStringLiteral("keyPath"), m_keyPath);

    int index = hostIndex(id);
    if (index >= 0)
        m_hosts[index] = copy;
    else
        m_hosts.append(copy);

    QJsonArray array;
    for (const QVariant &value : m_hosts)
        array.append(QJsonObject::fromVariantMap(value.toMap()));
    m_settings.setValue(QStringLiteral("hosts"), QJsonDocument(array).toJson(QJsonDocument::Compact));
    m_settings.sync();
    emit hostsChanged();
    if (id == m_currentHostId)
        m_currentHost = copy;
}

void AppController::deleteHost(int index)
{
    if (index < 0 || index >= m_hosts.size())
        return;
    const QString id = m_hosts.at(index).toMap().value(QStringLiteral("id")).toString();
    m_hosts.removeAt(index);
    QJsonArray array;
    for (const QVariant &value : m_hosts)
        array.append(QJsonObject::fromVariantMap(value.toMap()));
    m_settings.setValue(QStringLiteral("hosts"), QJsonDocument(array).toJson(QJsonDocument::Compact));
    m_settings.remove(QStringLiteral("tabs/") + id);
    m_settings.sync();
    emit hostsChanged();
    if (id == m_currentHostId)
        disconnectHost();
}

void AppController::generateKeyFor(int index)
{
    Q_UNUSED(index)
    QString error;
    m_publicKey = SshManager::ensureKey(m_keyPath, &error);
    emit publicKeyChanged();
    if (m_publicKey.isEmpty() && !error.isEmpty())
        emit toast(error);
}

// ---------------------------------------------------------------- conversion

QVariantList AppController::convertSessions(const QJsonArray &sessions, const QStringList &active,
                                            const QStringList &tabs)
{
    QVariantList list;
    for (const QJsonValue &value : sessions) {
        const QJsonObject session = value.toObject();
        const QString id = session.value(QStringLiteral("id")).toString();
        QVariantMap map;
        map.insert(QStringLiteral("id"), id);
        map.insert(QStringLiteral("title"), util::sessionTitle(session));
        map.insert(QStringLiteral("directory"), util::sessionDirectory(session));
        map.insert(QStringLiteral("agent"), session.value(QStringLiteral("agent")).toString());
        map.insert(QStringLiteral("model"),
                   session.value(QStringLiteral("model")).toObject().value(QStringLiteral("id")).toString());
        map.insert(QStringLiteral("running"), active.contains(id));
        map.insert(QStringLiteral("open"), tabs.contains(id));
        map.insert(QStringLiteral("updated"), util::sessionUpdated(session));
        map.insert(QStringLiteral("updatedText"), util::timeAgo(util::sessionUpdated(session)));
        list.append(map);
    }
    std::sort(list.begin(), list.end(), [](const QVariant &a, const QVariant &b) {
        const QVariantMap left = a.toMap();
        const QVariantMap right = b.toMap();
        if (left.value(QStringLiteral("running")).toBool() != right.value(QStringLiteral("running")).toBool())
            return left.value(QStringLiteral("running")).toBool();
        return left.value(QStringLiteral("updated")).toLongLong() > right.value(QStringLiteral("updated")).toLongLong();
    });
    return list;
}

QVariantList AppController::convertMessages(const QJsonArray &messages)
{
    QVariantList list;
    for (const QJsonValue &value : messages)
        list.append(convertMessage(value.toObject()));
    return list;
}

QVariantMap AppController::convertMessage(const QJsonObject &message)
{
    QVariantMap map;
    map.insert(QStringLiteral("id"), message.value(QStringLiteral("id")).toString());
    const QString type = message.value(QStringLiteral("type")).toString();
    map.insert(QStringLiteral("type"), type);
    map.insert(QStringLiteral("text"), message.value(QStringLiteral("text")).toString());
    map.insert(QStringLiteral("outcome"), message.value(QStringLiteral("outcome")).toString());
    map.insert(QStringLiteral("command"), message.value(QStringLiteral("command")).toString());
    map.insert(QStringLiteral("shellStatus"), message.value(QStringLiteral("status")).toString());
    map.insert(QStringLiteral("shellOutput"),
               message.value(QStringLiteral("output")).toObject().value(QStringLiteral("output")).toString());
    map.insert(QStringLiteral("time"),
               util::timeAgo(static_cast<qint64>(message.value(QStringLiteral("time")).toObject()
                                                     .value(QStringLiteral("created")).toDouble())));

    QVariantList files;
    const QJsonArray array = message.value(QStringLiteral("files")).toArray();
    for (const QJsonValue &value : array) {
        const QJsonObject file = value.toObject();
        QVariantMap fileMap;
        fileMap.insert(QStringLiteral("mime"), file.value(QStringLiteral("mime")).toString());
        fileMap.insert(QStringLiteral("name"), file.value(QStringLiteral("name")).toString());
        fileMap.insert(QStringLiteral("data"), file.value(QStringLiteral("data")).toString());
        files.append(fileMap);
    }
    map.insert(QStringLiteral("files"), files);
    map.insert(QStringLiteral("parts"), convertParts(message.value(QStringLiteral("content")).toArray()));
    return map;
}

QVariantList AppController::convertParts(const QJsonArray &content)
{
    QVariantList parts;
    for (const QJsonValue &value : content) {
        const QJsonObject part = value.toObject();
        const QString type = part.value(QStringLiteral("type")).toString();
        QVariantMap map;
        map.insert(QStringLiteral("type"), type);
        if (type == QLatin1String("text") || type == QLatin1String("reasoning")) {
            map.insert(QStringLiteral("text"), part.value(QStringLiteral("text")).toString());
            if (type == QLatin1String("text") && map.value(QStringLiteral("text")).toString().trimmed().isEmpty())
                continue;
        } else if (type == QLatin1String("tool")) {
            const QJsonObject state = part.value(QStringLiteral("state")).toObject();
            map.insert(QStringLiteral("name"), part.value(QStringLiteral("name")).toString());
            map.insert(QStringLiteral("status"), state.value(QStringLiteral("status")).toString());
            map.insert(QStringLiteral("summary"), util::toolSummary(part));
            map.insert(QStringLiteral("output"), util::toolOutput(part));
        } else {
            continue;
        }
        parts.append(map);
    }
    return parts;
}

QString AppController::sessionField(const QString &sessionId, const QString &field) const
{
    for (const QVariant &value : m_sessions) {
        const QVariantMap session = value.toMap();
        if (session.value(QStringLiteral("id")).toString() == sessionId)
            return session.value(field).toString();
    }
    return QString();
}
