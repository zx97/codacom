#include "util.h"

#include <QDateTime>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonValue>
#include <QRegularExpression>
#include <QUrl>

QList<QByteArray> SseParser::feed(const QByteArray &line)
{
    QByteArray clean = line;
    if (clean.endsWith('\r'))
        clean.chop(1);

    if (clean.isEmpty()) {
        if (m_data.isEmpty())
            return {};
        const QByteArray payload = m_data;
        m_data.clear();
        return {payload};
    }

    if (clean.startsWith(':'))
        return {};

    const int colon = clean.indexOf(':');
    const QByteArray field = colon < 0 ? clean : clean.left(colon);
    if (field != "data")
        return {};

    QByteArray value = colon < 0 ? QByteArray() : clean.mid(colon + 1);
    if (value.startsWith(' '))
        value.remove(0, 1);
    if (!m_data.isEmpty())
        m_data.append('\n');
    m_data.append(value);
    return {};
}

void SseParser::reset()
{
    m_data.clear();
}

namespace util {

QString discoveryScript()
{
    return QStringLiteral(R"SCRIPT(set -u
state_dir="${XDG_STATE_HOME:-$HOME/.local/state}/opencode"
service_file="$state_dir/service.json"
notes=""
password=""
if [ -r "$service_file" ]; then
  password=$(sed -n 's/.*"password"[[:space:]]*:[[:space:]]*"\([^"\\]*\(\\.[^"\\]*\)*\)".*/\1/p' "$service_file" | head -n 1 | sed 's/\\"/"/g')
else
  notes="service.json introuvable ($service_file)"
fi
url=""
for candidate in opencode "$HOME/.opencode/bin/opencode" "$HOME/.local/bin/opencode" /usr/local/bin/opencode /usr/bin/opencode; do
  if command -v "$candidate" >/dev/null 2>&1; then
    out=$("$candidate" service status 2>/dev/null | tr -d '\r' | head -n 1)
    case "$out" in
      http://*|https://*) url="$out"; break ;;
    esac
  fi
done
if [ -z "$url" ]; then
  notes="${notes}${notes:+; }opencode service status indisponible"
fi
if [ -n "$notes" ]; then
  printf 'error=%s\n' "$notes"
fi
printf 'password=%s\n' "$password"
printf 'url=%s\n' "$url"
)SCRIPT");
}

QHash<QString, QString> parseKeyValues(const QString &text)
{
    QHash<QString, QString> values;
    const QStringList lines = text.split(QLatin1Char('\n'));
    for (const QString &raw : lines) {
        QString line = raw;
        if (line.endsWith(QLatin1Char('\r')))
            line.chop(1);
        const int eq = line.indexOf(QLatin1Char('='));
        if (eq <= 0)
            continue;
        values.insert(line.left(eq), line.mid(eq + 1));
    }
    return values;
}

int parsePort(const QString &url)
{
    QString cleaned = url.trimmed();
    if (cleaned.isEmpty())
        return 0;
    if (!cleaned.contains(QStringLiteral("://")))
        cleaned.prepend(QStringLiteral("http://"));
    const QUrl parsed(cleaned);
    bool ok = false;
    int port = parsed.port();
    if (port <= 0) {
        const QString tail = cleaned.section(QLatin1Char(':'), -1);
        port = tail.toInt(&ok);
        if (!ok)
            return 0;
    }
    return (port > 0 && port < 65536) ? port : 0;
}

QString resolvePath(const QString &base, const QString &path)
{
    const QString combined = path.startsWith(QLatin1Char('/')) ? path : base + QLatin1Char('/') + path;
    QStringList parts;
    const QStringList segments = combined.split(QLatin1Char('/'));
    for (const QString &segment : segments) {
        if (segment.isEmpty() || segment == QLatin1String("."))
            continue;
        if (segment == QLatin1String("..")) {
            if (!parts.isEmpty())
                parts.removeLast();
        } else {
            parts.append(segment);
        }
    }
    return QLatin1Char('/') + parts.join(QLatin1Char('/'));
}

QString parentPath(const QString &path)
{
    QString trimmed = path;
    while (trimmed.endsWith(QLatin1Char('/')) && trimmed.size() > 1)
        trimmed.chop(1);
    if (trimmed.isEmpty() || trimmed == QLatin1String("/"))
        return QStringLiteral("/");
    const int slash = trimmed.lastIndexOf(QLatin1Char('/'));
    if (slash <= 0)
        return QStringLiteral("/");
    return trimmed.left(slash);
}

QString shortPath(const QString &path, int keep)
{
    if (path.isEmpty())
        return path;
    QStringList parts;
    const QStringList segments = path.split(QLatin1Char('/'));
    for (const QString &segment : segments) {
        if (!segment.isEmpty())
            parts.append(segment);
    }
    if (parts.size() <= keep)
        return path;
    while (parts.size() > keep)
        parts.removeFirst();
    return QStringLiteral("…/") + parts.join(QLatin1Char('/'));
}

QString timeAgo(qint64 millis)
{
    if (millis <= 0)
        return QString();
    const qint64 diff = qMax<qint64>(0, QDateTime::currentMSecsSinceEpoch() - millis);
    if (diff < 60000)
        return QStringLiteral("à l'instant");
    if (diff < 3600000)
        return QStringLiteral("il y a %1 min").arg(diff / 60000);
    if (diff < 86400000)
        return QStringLiteral("il y a %1 h").arg(diff / 3600000);
    if (diff < 7LL * 86400000)
        return QStringLiteral("il y a %1 j").arg(diff / 86400000);
    return QDateTime::fromMSecsSinceEpoch(millis).toString(QStringLiteral("dd/MM"));
}

static QString firstNonEmpty(const QJsonObject &object, const QStringList &keys)
{
    for (const QString &key : keys) {
        const QJsonValue value = object.value(key);
        if (value.isString() && !value.toString().isEmpty())
            return value.toString();
    }
    return QString();
}

QString toolSummary(const QJsonObject &toolPart)
{
    const QJsonObject state = toolPart.value(QStringLiteral("state")).toObject();
    const QJsonValue inputValue = state.value(QStringLiteral("input"));
    QString text;
    if (inputValue.isObject()) {
        const QJsonObject input = inputValue.toObject();
        text = firstNonEmpty(input,
                             {QStringLiteral("command"), QStringLiteral("filePath"), QStringLiteral("path"),
                              QStringLiteral("pattern"), QStringLiteral("query"), QStringLiteral("url"),
                              QStringLiteral("description"), QStringLiteral("prompt"), QStringLiteral("name")});
    } else if (inputValue.isString()) {
        text = inputValue.toString();
    }
    text.replace(QLatin1Char('\n'), QLatin1Char(' '));
    return text.left(140).trimmed();
}

QString toolOutput(const QJsonObject &toolPart)
{
    const QJsonObject state = toolPart.value(QStringLiteral("state")).toObject();
    const QJsonArray content = state.value(QStringLiteral("content")).toArray();
    QStringList texts;
    for (const QJsonValue &value : content) {
        const QJsonObject part = value.toObject();
        if (part.value(QStringLiteral("text")).isString())
            texts.append(part.value(QStringLiteral("text")).toString());
    }
    if (!texts.isEmpty())
        return texts.join(QLatin1Char('\n'));
    return QString::fromUtf8(QJsonDocument(state.value(QStringLiteral("error")).toObject()).toJson(QJsonDocument::Compact));
}

QString encodeDirectory(const QString &directory)
{
    // encodeURIComponent keeps unreserved characters and escapes the rest.
    return QString::fromLatin1(QUrl::toPercentEncoding(directory, QByteArray(), QByteArray()));
}

QString sessionTitle(const QJsonObject &session)
{
    const QString title = session.value(QStringLiteral("title")).toString();
    return title.isEmpty() ? session.value(QStringLiteral("id")).toString() : title;
}

QString sessionDirectory(const QJsonObject &session)
{
    return session.value(QStringLiteral("location")).toObject().value(QStringLiteral("directory")).toString();
}

qint64 sessionUpdated(const QJsonObject &session)
{
    return static_cast<qint64>(session.value(QStringLiteral("time")).toObject().value(QStringLiteral("updated")).toDouble());
}

bool isRootSession(const QJsonObject &session)
{
    const QJsonValue parent = session.value(QStringLiteral("parentID"));
    return parent.isUndefined() || parent.isNull() || parent.toString().isEmpty();
}

QString base64(const QByteArray &data)
{
    return QString::fromLatin1(data.toBase64());
}

} // namespace util
