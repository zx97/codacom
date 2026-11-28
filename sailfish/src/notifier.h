#ifndef NOTIFIER_H
#define NOTIFIER_H

#include <QString>

/** Desktop notifications through org.freedesktop.Notifications (Nemo on Sailfish). */
class Notifier
{
public:
    static void notify(const QString &title, const QString &body);
};

#endif // NOTIFIER_H
