#include "notifier.h"

#include <QDBusConnection>
#include <QDBusMessage>
#include <QStringList>
#include <QVariantMap>

void Notifier::notify(const QString &title, const QString &body)
{
    QDBusMessage message = QDBusMessage::createMethodCall(
        QStringLiteral("org.freedesktop.Notifications"),
        QStringLiteral("/org/freedesktop/Notifications"),
        QStringLiteral("org.freedesktop.Notifications"),
        QStringLiteral("Notify"));

    QVariantMap hints;
    hints.insert(QStringLiteral("urgency"), 1);

    message << QStringLiteral("codacom")
            << 0u
            << QString()
            << title
            << body
            << QStringList()
            << hints
            << 5000;

    QDBusConnection::sessionBus().call(message, QDBus::NoBlock);
}
