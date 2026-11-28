#include "sshmanager.h"

#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QHostAddress>
#include <QTcpServer>
#include <QTcpSocket>
#include <QTemporaryDir>
#include <QThread>

namespace {
const int kConnectTimeoutMs = 20000;
const int kUploadTimeoutMs = 180000;
}

SshManager::SshManager(QObject *parent)
    : QObject(parent)
{
}

QString SshManager::ensureKey(const QString &keyPath, QString *error)
{
    const QFileInfo info(keyPath);
    QDir().mkpath(info.absolutePath());
    QFile::setPermissions(info.absolutePath(), QFileDevice::ReadOwner | QFileDevice::WriteOwner | QFileDevice::ExeOwner);

    if (!QFile::exists(keyPath)) {
        QProcess process;
        process.setProgram(QStringLiteral("ssh-keygen"));
        process.setArguments({QStringLiteral("-q"), QStringLiteral("-t"), QStringLiteral("ed25519"),
                              QStringLiteral("-N"), QString(), QStringLiteral("-C"),
                              QStringLiteral("codacom-sailfish"), QStringLiteral("-f"), keyPath});
        process.start();
        if (!process.waitForStarted(5000)) {
            if (error)
                *error = QObject::tr("ssh-keygen introuvable");
            return QString();
        }
        process.waitForFinished(kConnectTimeoutMs);
        if (process.exitStatus() != QProcess::NormalExit || process.exitCode() != 0) {
            if (error) {
                *error = QObject::tr("Génération de clé impossible : %1")
                             .arg(QString::fromUtf8(process.readAllStandardError()).trimmed());
            }
            return QString();
        }
    }

    QFile::setPermissions(keyPath, QFileDevice::ReadOwner | QFileDevice::WriteOwner);
    return readPublicKey(keyPath);
}

QString SshManager::readPublicKey(const QString &keyPath)
{
    QFile file(keyPath + QStringLiteral(".pub"));
    if (!file.open(QIODevice::ReadOnly | QIODevice::Text))
        return QString();
    return QString::fromUtf8(file.readAll()).trimmed();
}

QString SshManager::sanitized(const QString &name)
{
    QString clean = name;
    for (int i = 0; i < clean.size(); ++i) {
        const QChar c = clean.at(i);
        const bool ok = (c >= QLatin1Char('a') && c <= QLatin1Char('z'))
            || (c >= QLatin1Char('A') && c <= QLatin1Char('Z'))
            || (c >= QLatin1Char('0') && c <= QLatin1Char('9'))
            || c == QLatin1Char('.') || c == QLatin1Char('-') || c == QLatin1Char('_');
        if (!ok)
            clean[i] = QLatin1Char('_');
    }
    return clean.isEmpty() ? QStringLiteral("upload.bin") : clean;
}

QStringList SshManager::baseArgs(const Config &config) const
{
    return {
        QStringLiteral("-F"), QStringLiteral("/dev/null"),
        QStringLiteral("-p"), QString::number(config.port),
        QStringLiteral("-i"), config.keyPath,
        QStringLiteral("-o"), QStringLiteral("IdentitiesOnly=yes"),
        QStringLiteral("-o"), QStringLiteral("BatchMode=yes"),
        QStringLiteral("-o"), QStringLiteral("StrictHostKeyChecking=accept-new"),
        QStringLiteral("-o"), QStringLiteral("UserKnownHostsFile=") + config.knownHostsPath,
        QStringLiteral("-o"), QStringLiteral("ConnectTimeout=10"),
        QStringLiteral("-o"), QStringLiteral("LogLevel=ERROR"),
    };
}

bool SshManager::exec(const Config &config, const QString &script, QByteArray *output, QString *error,
                      int timeoutMs)
{
    QProcess process;
    process.setProgram(QStringLiteral("ssh"));
    // The script is passed as one argument: ssh hands it verbatim to the remote shell.
    process.setArguments(baseArgs(config) + QStringList{config.user + QLatin1Char('@') + config.host, script});
    process.start();
    if (!process.waitForStarted(5000)) {
        if (error)
            *error = QObject::tr("Impossible de lancer ssh");
        return false;
    }
    if (!process.waitForFinished(timeoutMs)) {
        process.kill();
        process.waitForFinished(2000);
        if (error)
            *error = QObject::tr("Délai dépassé sur la commande distante");
        return false;
    }
    const QByteArray stdoutBytes = process.readAllStandardOutput();
    const QByteArray stderrBytes = process.readAllStandardError();
    if (output)
        *output = stdoutBytes;
    if (process.exitStatus() != QProcess::NormalExit || process.exitCode() != 0) {
        if (error) {
            QString detail = QString::fromUtf8(stderrBytes).trimmed();
            if (detail.isEmpty())
                detail = QString::fromUtf8(stdoutBytes).trimmed();
            *error = QObject::tr("Échec SSH (%1) : %2").arg(process.exitCode()).arg(detail.left(300));
        }
        return false;
    }
    return true;
}

bool SshManager::startTunnel(const Config &config, int remotePort, int *localPort, QString *error)
{
    stopTunnel();

    int port = 0;
    {
        QTcpServer probe;
        if (!probe.listen(QHostAddress::LocalHost, 0)) {
            if (error)
                *error = QObject::tr("Aucun port local disponible");
            return false;
        }
        port = probe.serverPort();
    }

    m_stopping = false;
    m_tunnel = new QProcess(this);
    m_tunnel->setProgram(QStringLiteral("ssh"));
    m_tunnel->setArguments(baseArgs(config) + QStringList{
        QStringLiteral("-N"),
        QStringLiteral("-o"), QStringLiteral("ExitOnForwardFailure=yes"),
        QStringLiteral("-o"), QStringLiteral("ServerAliveInterval=20"),
        QStringLiteral("-o"), QStringLiteral("ServerAliveCountMax=3"),
        QStringLiteral("-L"), QStringLiteral("127.0.0.1:%1:127.0.0.1:%2").arg(port).arg(remotePort),
        config.user + QLatin1Char('@') + config.host,
    });

    QProcess *process = m_tunnel;
    connect(process, static_cast<void (QProcess::*)(int, QProcess::ExitStatus)>(&QProcess::finished), this,
            [this, process](int code, QProcess::ExitStatus) {
                if (m_stopping || process != m_tunnel)
                    return;
                const QString detail = QString::fromUtf8(process->readAllStandardError()).trimmed();
                emit tunnelDied(detail.isEmpty()
                                    ? SshManager::tr("Tunnel SSH terminé (code %1)").arg(code)
                                    : detail.left(300));
            });
    process->start();
    if (!process->waitForStarted(5000)) {
        if (error)
            *error = QObject::tr("Impossible de lancer le tunnel SSH");
        stopTunnel();
        return false;
    }

    // Give the forward a moment to come up, then check the local port.
    for (int attempt = 0; attempt < 30; ++attempt) {
        if (process->state() != QProcess::Running) {
            const QString detail = QString::fromUtf8(process->readAllStandardError()).trimmed();
            if (error)
                *error = QObject::tr("Tunnel SSH refusé : %1").arg(detail.left(300));
            stopTunnel();
            return false;
        }
        QTcpSocket socket;
        socket.connectToHost(QHostAddress::LocalHost, static_cast<quint16>(port));
        if (socket.waitForConnected(200)) {
            socket.disconnectFromHost();
            if (localPort)
                *localPort = port;
            return true;
        }
        QThread::msleep(100);
    }

    if (error)
        *error = QObject::tr("Le tunnel SSH n'écoute pas sur le port local");
    stopTunnel();
    return false;
}

void SshManager::stopTunnel()
{
    if (!m_tunnel)
        return;
    m_stopping = true;
    QProcess *process = m_tunnel;
    m_tunnel = nullptr;
    process->disconnect(this);
    process->terminate();
    if (!process->waitForFinished(2000)) {
        process->kill();
        process->waitForFinished(1000);
    }
    process->deleteLater();
}

bool SshManager::isRunning() const
{
    return m_tunnel && m_tunnel->state() == QProcess::Running;
}

bool SshManager::upload(const Config &config, const QString &fileName, const QByteArray &data,
                        QString *remotePath, QString *error)
{
    const QString safe = sanitized(fileName);
    const QString script = QStringLiteral(
        "d=\"$HOME/.cache/codacom/uploads\"; mkdir -p \"$d\" || exit 1; "
        "cat > \"$d/%1\" || exit 1; printf %s \"$d/%1\"").arg(safe);

    QProcess process;
    process.setProgram(QStringLiteral("ssh"));
    process.setArguments(baseArgs(config) + QStringList{config.user + QLatin1Char('@') + config.host, script});
    process.start();
    if (!process.waitForStarted(5000)) {
        if (error)
            *error = QObject::tr("Impossible de lancer ssh");
        return false;
    }
    process.write(data);
    process.closeWriteChannel();
    if (!process.waitForFinished(kUploadTimeoutMs)) {
        process.kill();
        process.waitForFinished(2000);
        if (error)
            *error = QObject::tr("Envoi de la pièce jointe interrompu");
        return false;
    }
    if (process.exitStatus() != QProcess::NormalExit || process.exitCode() != 0) {
        if (error) {
            *error = QObject::tr("Envoi refusé : %1")
                         .arg(QString::fromUtf8(process.readAllStandardError()).trimmed().left(300));
        }
        return false;
    }
    const QString path = QString::fromUtf8(process.readAllStandardOutput()).trimmed();
    if (path.isEmpty()) {
        if (error)
            *error = QObject::tr("Chemin distant introuvable après l'envoi");
        return false;
    }
    if (remotePath)
        *remotePath = path;
    return true;
}
