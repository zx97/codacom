#include <QDebug>
#include <QFile>
#include <QFontDatabase>
#include <QGuiApplication>
#include <QLocale>
#include <QQuickView>
#include <QTranslator>
#include <QQmlContext>
#include <QScopedPointer>

#include <sailfishapp.h>

#include <cstdio>

#include "appcontroller.h"

/**
 * `-L`/`--licence` must work without a display (over SSH, in a build script),
 * so it is answered before any QGuiApplication is created.
 */
static bool printLicenseIfRequested(int argc, char *argv[])
{
    for (int i = 1; i < argc; ++i) {
        const QString argument = QString::fromLocal8Bit(argv[i]);
        if (argument != QStringLiteral("-L") && argument != QStringLiteral("--licence")
            && argument != QStringLiteral("--license")) {
            continue;
        }
        QFile file(QStringLiteral(":/LICENSE"));
        if (!file.open(QIODevice::ReadOnly)) {
            std::fputs("licence indisponible dans le binaire\n", stderr);
            return true;
        }
        const QByteArray text = file.readAll();
        std::fwrite(text.constData(), 1, static_cast<size_t>(text.size()), stdout);
        return true;
    }
    return false;
}

int main(int argc, char *argv[])
{
    if (printLicenseIfRequested(argc, argv))
        return 0;

    QScopedPointer<QGuiApplication> app(SailfishApp::application(argc, argv));
    // English translation for non-French locales; French is the source language.
    QTranslator translator;
    const QString translations = SailfishApp::pathTo(QStringLiteral("translations")).toLocalFile();
    const QLocale locale = QLocale::system();
    bool translated = translator.load(locale, QStringLiteral("harbour-codacom"), QStringLiteral("-"), translations);
    if (!translated && locale.language() != QLocale::French)
        translated = translator.load(QStringLiteral("harbour-codacom-en"), translations);
    if (translated) {
        app->installTranslator(&translator);
        qInfo() << "codacom: translations loaded for" << locale.name();
    } else {
        qInfo() << "codacom: no translation for" << locale.name() << "- using source strings";
    }

    // Identity follows the package name: SailfishApp::pathTo() then resolves to
    // /usr/share/harbour-codacom, and QStandardPaths to the same app data dir.
    app->setOrganizationName(QStringLiteral("harbour-codacom"));
    app->setApplicationName(QStringLiteral("harbour-codacom"));

    // Terminal font with full box-drawing coverage, so ASCII diagrams align.
    const int fontId = QFontDatabase::addApplicationFont(
        QStringLiteral(":/fonts/JetBrainsMono-Regular.ttf"));
    if (fontId >= 0) {
        qInfo() << "codacom: terminal font" << QFontDatabase::applicationFontFamilies(fontId);
    } else {
        qWarning() << "codacom: terminal font missing from resources";
    }

    // Declared before the view so it outlives the QML engine teardown.
    AppController controller;

    QScopedPointer<QQuickView> view(SailfishApp::createView());
    view->rootContext()->setContextProperty(QStringLiteral("controller"), &controller);

    QObject::connect(app.data(), &QGuiApplication::applicationStateChanged, &controller,
                     [&controller](Qt::ApplicationState state) {
                         controller.setAppActive(state == Qt::ApplicationActive);
                     });

    view->setSource(SailfishApp::pathTo(QStringLiteral("qml/codacom.qml")));
    view->show();
    return app->exec();
}
