#include "opencodeapi.h"
#include "sshmanager.h"
#include "util.h"

#include <QJsonArray>
#include <QJsonObject>
#include <QSignalSpy>

#include <QDir>
#include <QProcess>
#include <QTemporaryDir>
#include <QtTest>

class TstUtil : public QObject
{
    Q_OBJECT

private slots:
    void sseFrames();
    void sseIgnoresComments();
    void keyValues();
    void ports();
    void paths();
    void discoveryScriptRuns();
};

void TstUtil::sseFrames()
{
    SseParser parser;
    QVERIFY(parser.feed("data: {\"type\":\"server.connected\"}").isEmpty());
    const QList<QByteArray> payloads = parser.feed("");
    QCOMPARE(payloads.size(), 1);
    QCOMPARE(payloads.first(), QByteArray("{\"type\":\"server.connected\"}"));
}

void TstUtil::sseIgnoresComments()
{
    SseParser parser;
    QVERIFY(parser.feed(": heartbeat").isEmpty());
    QVERIFY(parser.feed("event: message").isEmpty());
    QVERIFY(parser.feed("id: 42").isEmpty());
    QVERIFY(parser.feed("").isEmpty());

    parser.feed("data: line1");
    parser.feed("data: line2");
    const QList<QByteArray> payloads = parser.feed("");
    QCOMPARE(payloads, QList<QByteArray>{"line1\nline2"});
}

void TstUtil::keyValues()
{
    const QHash<QString, QString> values =
        util::parseKeyValues(QStringLiteral("password=s3cr3t\r\nurl=http://127.0.0.1:49374\n\nerror=\n"));
    QCOMPARE(values.value(QStringLiteral("password")), QStringLiteral("s3cr3t"));
    QCOMPARE(values.value(QStringLiteral("url")), QStringLiteral("http://127.0.0.1:49374"));
    QCOMPARE(values.value(QStringLiteral("error")), QString());
}

void TstUtil::ports()
{
    QCOMPARE(util::parsePort(QStringLiteral("http://127.0.0.1:49374")), 49374);
    QCOMPARE(util::parsePort(QStringLiteral("https://localhost:4096/")), 4096);
    QCOMPARE(util::parsePort(QStringLiteral("127.0.0.1:8080")), 8080);
    QCOMPARE(util::parsePort(QStringLiteral("")), 0);
    QCOMPARE(util::parsePort(QStringLiteral("pas une url")), 0);
    QCOMPARE(util::parsePort(QStringLiteral("http://127.0.0.1:0")), 0);
}

void TstUtil::paths()
{
    QCOMPARE(util::resolvePath(QStringLiteral("/srv/work"), QStringLiteral("src/demo/")),
             QStringLiteral("/srv/work/src/demo"));
    QCOMPARE(util::resolvePath(QStringLiteral("/srv/work"), QStringLiteral("../../../home/dev/")),
             QStringLiteral("/home/dev"));
    QCOMPARE(util::resolvePath(QStringLiteral("/a/b"), QStringLiteral("../..")), QStringLiteral("/"));
    QCOMPARE(util::parentPath(QStringLiteral("/srv/work/project/")), QStringLiteral("/srv/work"));
    QCOMPARE(util::parentPath(QStringLiteral("/")), QStringLiteral("/"));
    QCOMPARE(util::shortPath(QStringLiteral("/srv/work/src/codacom"), 2), QStringLiteral("…/src/codacom"));
}

void TstUtil::discoveryScriptRuns()
{
    QTemporaryDir home;
    QVERIFY(home.isValid());
    QDir().mkpath(home.path() + QStringLiteral("/.local/state/opencode"));
    QFile service(home.path() + QStringLiteral("/.local/state/opencode/service.json"));
    QVERIFY(service.open(QIODevice::WriteOnly));
    service.write("{\"password\":\"pa ss\\\"word\"}");
    service.close();
    QDir().mkpath(home.path() + QStringLiteral("/.opencode/bin"));
    QFile fake(home.path() + QStringLiteral("/.opencode/bin/opencode"));
    QVERIFY(fake.open(QIODevice::WriteOnly));
    fake.write("#!/bin/sh\necho http://127.0.0.1:43210\n");
    fake.close();
    fake.setPermissions(QFileDevice::ReadOwner | QFileDevice::WriteOwner | QFileDevice::ExeOwner);

    QProcess process;
    QProcessEnvironment env = QProcessEnvironment::systemEnvironment();
    env.insert(QStringLiteral("HOME"), home.path());
    env.remove(QStringLiteral("XDG_STATE_HOME"));
    process.setProcessEnvironment(env);
    process.setProgram(QStringLiteral("/bin/sh"));
    process.setArguments({QStringLiteral("-c"), util::discoveryScript()});
    process.start();
    QVERIFY(process.waitForFinished(10000));
    QCOMPARE(process.exitCode(), 0);

    const QHash<QString, QString> values = util::parseKeyValues(QString::fromUtf8(process.readAllStandardOutput()));
    QCOMPARE(values.value(QStringLiteral("password")), QStringLiteral("pa ss\"word"));
    QCOMPARE(util::parsePort(values.value(QStringLiteral("url"))), 43210);
}

class TstIntegration : public QObject
{
    Q_OBJECT

private slots:
    void fullStack();
};

void TstIntegration::fullStack()
{
    const QString key = qEnvironmentVariable("CODACOM_IT_KEY");
    if (key.isEmpty())
        QSKIP("définir CODACOM_IT_KEY vers une clé autorisée sur l'hôte de test");

    SshManager::Config config;
    config.host = qEnvironmentVariable("CODACOM_IT_HOST", "127.0.0.1");
    config.port = 22;
    config.user = qEnvironmentVariable("CODACOM_IT_USER", "defaultuser");
    config.keyPath = key;
    config.knownHostsPath = QDir::tempPath() + QStringLiteral("/codacom-it-known_hosts");
    QFile::remove(config.knownHostsPath);

    SshManager ssh;
    QByteArray output;
    QString error;
    QVERIFY2(ssh.exec(config, util::discoveryScript(), &output, &error), qPrintable(error));
    const QHash<QString, QString> values = util::parseKeyValues(QString::fromUtf8(output));
    const int remotePort = util::parsePort(values.value(QStringLiteral("url")));
    QVERIFY(remotePort > 0);
    const QString password = values.value(QStringLiteral("password"));
    QVERIFY(!password.isEmpty());

    int localPort = 0;
    QVERIFY2(ssh.startTunnel(config, remotePort, &localPort, &error), qPrintable(error));
    QVERIFY(ssh.isRunning());

    OpenCodeApi api;
    api.configure(QStringLiteral("http://127.0.0.1:%1").arg(localPort), password);

    QSignalSpy infoSpy(&api, &OpenCodeApi::infoReceived);
    api.info();
    QVERIFY2(infoSpy.wait(15000), "pas de réponse à /api/info");
    QVERIFY(!infoSpy.first().first().toJsonObject().value(QStringLiteral("version")).toString().isEmpty());

    QSignalSpy sessionsSpy(&api, &OpenCodeApi::sessionsReceived);
    api.sessions();
    QVERIFY2(sessionsSpy.wait(15000), "pas de réponse à /api/session");
    const QJsonArray sessions = sessionsSpy.first().first().toJsonArray();
    QVERIFY(!sessions.isEmpty());

    const QJsonObject session = sessions.first().toObject();
    const QString sessionId = session.value(QStringLiteral("id")).toString();
    const QString directory = util::sessionDirectory(session);
    QVERIFY(!sessionId.isEmpty());

    QSignalSpy messagesSpy(&api, &OpenCodeApi::messagesReceived);
    api.messages(sessionId, directory);
    QVERIFY2(messagesSpy.wait(15000), "pas de réponse à /api/session/{id}/message");
    QCOMPARE(messagesSpy.first().first().toString(), sessionId);

    QSignalSpy eventSpy(&api, &OpenCodeApi::eventReceived);
    api.startEvents();
    QVERIFY2(eventSpy.wait(15000), "pas d'événement SSE");
    QVERIFY(!eventSpy.first().first().toJsonObject().value(QStringLiteral("type")).toString().isEmpty());

    QSignalSpy locationSpy(&api, &OpenCodeApi::directoryListed);
    api.listDirectory(directory);
    QVERIFY2(locationSpy.wait(15000), "pas de réponse à /api/fs/list");

    api.stopEvents();
    ssh.stopTunnel();
}

int main(int argc, char *argv[])
{
    QCoreApplication app(argc, argv);
    int status = 0;
    {
        TstUtil util;
        status |= QTest::qExec(&util, argc, argv);
    }
    {
        TstIntegration integration;
        status |= QTest::qExec(&integration, argc, argv);
    }
    return status;
}

#include "tst_util.moc"
