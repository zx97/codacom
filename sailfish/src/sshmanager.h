#ifndef SSHMANAGER_H
#define SSHMANAGER_H

#include <QByteArray>
#include <QObject>
#include <QProcess>
#include <QString>

/**
 * SSH transport based on the system OpenSSH client.
 *
 * Sailfish ships `ssh` and `ssh-keygen`; using them keeps the huge,
 * security-sensitive part (key exchange, ciphers, host key checks) out of the
 * app. The private key lives in the app's private data directory and is never
 * exposed to the QML layer.
 */
class SshManager : public QObject
{
    Q_OBJECT

public:
    struct Config {
        QString host;
        int port = 22;
        QString user;
        QString keyPath;
        QString knownHostsPath;
    };

    explicit SshManager(QObject *parent = nullptr);

    /** Creates an ed25519 key when missing; returns the public key line. */
    static QString ensureKey(const QString &keyPath, QString *error);
    static QString readPublicKey(const QString &keyPath);

    /** Runs a script on the remote host and returns its stdout. */
    bool exec(const Config &config, const QString &script, QByteArray *output, QString *error,
              int timeoutMs = 30000);

    /** Opens 127.0.0.1:<local> -> 127.0.0.1:<remotePort> through SSH. */
    bool startTunnel(const Config &config, int remotePort, int *localPort, QString *error);
    void stopTunnel();
    bool isRunning() const;

    /** Streams bytes to ~/.cache/codacom/uploads/<fileName> and returns the remote path. */
    bool upload(const Config &config, const QString &fileName, const QByteArray &data,
                QString *remotePath, QString *error);

signals:
    void tunnelDied(const QString &reason);

private:
    QStringList baseArgs(const Config &config) const;
    static QString sanitized(const QString &name);

    QProcess *m_tunnel = nullptr;
    bool m_stopping = false;
};

#endif // SSHMANAGER_H
