#ifndef UTIL_H
#define UTIL_H

#include <QByteArray>
#include <QHash>
#include <QJsonObject>
#include <QList>
#include <QString>
#include <QStringList>

/**
 * Incremental parser for `text/event-stream` frames.
 * Mirrors the Android implementation (SseParser.kt) so both clients behave the same.
 */
class SseParser
{
public:
    QList<QByteArray> feed(const QByteArray &line);
    void reset();

private:
    QByteArray m_data;
};

namespace util {

/** POSIX script printing `password=`, `url=` and optionally `error=`. */
QString discoveryScript();

/** Parses the `key=value` lines printed by discoveryScript(). */
QHash<QString, QString> parseKeyValues(const QString &text);

/** Extracts the port from `http://127.0.0.1:49374`. */
int parsePort(const QString &url);

QString resolvePath(const QString &base, const QString &path);
QString parentPath(const QString &path);
QString shortPath(const QString &path, int keep = 2);
QString timeAgo(qint64 millis);

QString toolSummary(const QJsonObject &toolPart);
QString toolOutput(const QJsonObject &toolPart);

/** `x-opencode-directory` value (encodeURIComponent equivalent). */
QString encodeDirectory(const QString &directory);

QString sessionTitle(const QJsonObject &session);
QString sessionDirectory(const QJsonObject &session);
qint64 sessionUpdated(const QJsonObject &session);
bool isRootSession(const QJsonObject &session);

QString base64(const QByteArray &data);

} // namespace util

#endif // UTIL_H
