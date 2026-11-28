QT += core gui network dbus testlib
CONFIG += console testcase c++11
CONFIG -= app_bundle
TEMPLATE = app
TARGET = tst_codacom

INCLUDEPATH += ../src
SOURCES += tst_util.cpp \
           ../src/util.cpp \
           ../src/sshmanager.cpp \
           ../src/opencodeapi.cpp \
           ../src/appcontroller.cpp \
           ../src/notifier.cpp
HEADERS += ../src/util.h \
           ../src/sshmanager.h \
           ../src/opencodeapi.h \
           ../src/appcontroller.h \
           ../src/notifier.h
