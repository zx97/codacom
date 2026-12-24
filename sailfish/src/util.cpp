#include "util.h"

#include <QDateTime>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonValue>
#include <QRegularExpression>
#include <QSet>
#include <QUrl>
#include <QVector>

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

namespace {

constexpr int MAX_DIAGRAM_LINES = 400;
constexpr int MAX_DIAGRAM_COLUMNS = 600;

bool isBoxDrawing(QChar c)
{
    const ushort u = c.unicode();
    return (u >= 0x2500 && u <= 0x257F) || (u >= 0x2580 && u <= 0x259F);
}

bool isConnectorChar(QChar c)
{
    return c == '|' || c == '+' || c == '-' || c == '^' || c == 'v'
        || c == '*' || c == '<' || c == '>' || c == ':';
}

/** Trimmed line made only of connector symbols, excluding a pure `---` rule. */
bool isConnectorOnly(const QString &trimmed)
{
    if (trimmed.isEmpty())
        return false;
    bool allDashes = true;
    for (const QChar c : trimmed) {
        if (!isConnectorChar(c))
            return false;
        if (c != '-')
            allDashes = false;
    }
    return !allDashes;
}

int firstNonSpace(const QString &line)
{
    for (int i = 0; i < line.size(); ++i) {
        if (line.at(i) != ' ')
            return i;
    }
    return -1;
}

int connectorColumn(const QString &line)
{
    if (!isConnectorOnly(line.trimmed()))
        return -1;
    return firstNonSpace(line);
}

struct Gap {
    int start;
    int end;
};

/** Runs of two or more spaces separating two non-blank cells. */
QList<Gap> gapsOf(const QString &line)
{
    QList<Gap> gaps;
    int i = 0;
    while (i < line.size()) {
        if (line.at(i) == ' ') {
            int j = i;
            while (j < line.size() && line.at(j) == ' ')
                ++j;
            if (j - i >= 2 && i > 0 && j < line.size())
                gaps.append({i, j});
            i = j;
        } else {
            ++i;
        }
    }
    return gaps;
}

/** Pipes at the same column on at least two lines: a table grid, not code. */
bool looksLikePipeGrid(const QStringList &lines)
{
    int piped = 0;
    QHash<int, int> perColumn;
    for (const QString &line : lines) {
        if (line.count('|') < 2)
            continue;
        ++piped;
        for (int i = 0; i < line.size(); ++i) {
            if (line.at(i) == '|')
                perColumn[i] += 1;
        }
    }
    if (piped < 2)
        return false;
    int shared = 0;
    for (auto it = perColumn.constBegin(); it != perColumn.constEnd(); ++it) {
        if (it.value() >= 2)
            ++shared;
    }
    return shared >= 2;
}

/** A bare `|` or `v` standing under the first column of another line. */
bool hasConnectorAlignment(const QStringList &lines)
{
    QSet<int> connectorColumns;
    for (const QString &line : lines) {
        const int column = connectorColumn(line);
        if (column >= 0)
            connectorColumns.insert(column);
    }
    if (connectorColumns.isEmpty())
        return false;
    for (const QString &line : lines) {
        if (connectorColumn(line) >= 0)
            continue;
        if (connectorColumns.contains(firstNonSpace(line)))
            return true;
    }
    return false;
}

bool hasAlignedColumns(const QStringList &lines)
{
    int width = 1;
    for (const QString &line : lines)
        width = qMax(width, line.size());
    QVector<int> hits(width, 0);
    QVector<bool> marked(width, false);
    int gapLines = 0;
    for (const QString &line : lines) {
        const QList<Gap> gaps = gapsOf(line);
        if (gaps.isEmpty())
            continue;
        ++gapLines;
        for (const Gap &gap : gaps) {
            for (int index = gap.start; index < gap.end; ++index)
                marked[index] = true;
        }
        for (int index = 0; index < width; ++index) {
            if (marked[index]) {
                hits[index] += 1;
                marked[index] = false;
            }
        }
    }
    if (gapLines < 2)
        return false;
    for (int count : hits) {
        if (count >= 2)
            return true;
    }
    return false;
}

} // namespace

bool isAlignedDiagram(const QString &text)
{
    static const QRegularExpression separator(
        QStringLiteral(R"(^\s*\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)+\|?\s*$)"));
    static const QRegularExpression frame(QStringLiteral(R"((?:^|\s)[+|`][-+]{2,})"));

    QString body = text;
    while (body.startsWith('\n'))
        body.remove(0, 1);
    QStringList content;
    for (QString line : body.split('\n')) {
        while (!line.isEmpty() && line.at(line.size() - 1).isSpace())
            line.chop(1);
        if (!line.trimmed().isEmpty())
            content.append(line);
    }
    if (content.size() < 2 || content.size() > MAX_DIAGRAM_LINES)
        return false;

    int maxLength = 0;
    int framedLines = 0;
    for (const QString &line : content) {
        maxLength = qMax(maxLength, line.size());
        int boxChars = 0;
        for (const QChar c : line) {
            if (isBoxDrawing(c))
                ++boxChars;
        }
        if (boxChars > 0)
            ++framedLines;
        if (boxChars >= 3)
            return true;
    }
    if (maxLength > MAX_DIAGRAM_COLUMNS)
        return false;
    if (framedLines >= 2)
        return true;

    int separators = 0;
    int frames = 0;
    for (const QString &line : content) {
        if (separator.match(line).hasMatch())
            ++separators;
        if (frame.match(line).hasMatch())
            ++frames;
    }
    if (separators > 0)
        return true;
    if (frames >= 2)
        return true;
    if (looksLikePipeGrid(content))
        return true;
    if (hasConnectorAlignment(content))
        return true;
    return hasAlignedColumns(content);
}

namespace {

bool isDiagramishLine(const QString &line)
{
    if (line.trimmed().isEmpty())
        return false;
    for (const QChar c : line) {
        if (isBoxDrawing(c))
            return true;
    }
    if (line.count('|') >= 2)
        return true;
    const QString trimmed = line.trimmed();
    if (isConnectorOnly(trimmed))
        return true;
    static const QRegularExpression frame(QStringLiteral(R"((?:^|\s)[+|`][-+]{2,})"));
    static const QRegularExpression arrows(QStringLiteral(R"((?:--?>|<-{1,2}|=>|<=|\|->|[→←↑↓]))"));
    static const QRegularExpression gap(QStringLiteral(R"(\S {2,}\S)"));
    if (frame.match(line).hasMatch())
        return true;
    if (arrows.match(line).hasMatch())
        return true;
    if (gap.match(trimmed).hasMatch())
        return true;
    // Indented lines join the run so the alignment check sees the whole block.
    return firstNonSpace(line) >= 2;
}

QList<TextBlock> splitPlainBlocks(const QString &text)
{
    const QStringList lines = text.split('\n');
    QList<TextBlock> out;
    QStringList buffer;
    auto flush = [&out, &buffer]() {
        if (buffer.isEmpty())
            return;
        const QString joined = buffer.join('\n');
        if (!joined.trimmed().isEmpty())
            out.append(TextBlock(joined, false, false));
        buffer.clear();
    };
    int i = 0;
    while (i < lines.size()) {
        if (isDiagramishLine(lines.at(i))) {
            int j = i;
            while (j < lines.size() && isDiagramishLine(lines.at(j)))
                ++j;
            const QString run = lines.mid(i, j - i).join('\n');
            if (j - i >= 2 && isAlignedDiagram(run)) {
                flush();
                out.append(TextBlock(run, false, true));
            } else {
                for (int k = i; k < j; ++k)
                    buffer.append(lines.at(k));
            }
            i = j;
        } else {
            buffer.append(lines.at(i));
            ++i;
        }
    }
    flush();
    return out;
}

} // namespace

QList<TextBlock> splitTextBlocks(const QString &text)
{
    QList<TextBlock> out;
    if (!text.contains(QStringLiteral("```")))
        return splitPlainBlocks(text);
    const QStringList parts = text.split(QStringLiteral("```"));
    for (int index = 0; index < parts.size(); ++index) {
        const QString &part = parts.at(index);
        if (part.isEmpty())
            continue;
        if (index % 2 == 1) {
            const int newline = part.indexOf('\n');
            const QString code = newline >= 0 ? part.mid(newline + 1) : part;
            const bool diagram = isAlignedDiagram(code);
            out.append(TextBlock(code, !diagram, diagram));
        } else {
            out += splitPlainBlocks(part);
        }
    }
    return out;
}

} // namespace util
