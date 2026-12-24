TARGET = harbour-codacom
CONFIG += sailfishapp sailfishapp_i18n

QT += network dbus

SOURCES += \
    src/main.cpp \
    src/appcontroller.cpp \
    src/notifier.cpp \
    src/opencodeapi.cpp \
    src/sshmanager.cpp \
    src/util.cpp

HEADERS += \
    src/appcontroller.h \
    src/notifier.h \
    src/opencodeapi.h \
    src/sshmanager.h \
    src/util.h

OTHER_FILES += \
    qml/codacom.qml \
    qml/cover/CoverPage.qml \
    qml/pages/HostsPage.qml \
    qml/pages/HostEditPage.qml \
    qml/pages/SessionsPage.qml \
    qml/pages/SessionPage.qml \
    qml/pages/FormPage.qml \
    qml/pages/AboutPage.qml \
    qml/pages/DirectoryPage.qml \
    qml/pages/DiagramPage.qml \
    qml/components/MessageItem.qml \
    qml/components/DiagramText.qml

TRANSLATIONS += translations/harbour-codacom-en.ts

RESOURCES += fonts.qrc \
             licenses.qrc

SAILFISHAPP_ICONS = 86x86 108x108 128x128 172x172 256x256

DISTFILES += \
    harbour-codacom.desktop \
    rpm/harbour-codacom.spec \
    rpm/harbour-codacom.changes
