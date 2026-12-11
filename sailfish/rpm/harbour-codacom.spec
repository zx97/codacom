Name:           harbour-codacom
Summary:        OpenCode session commander over SSH
Version:        0.1.2
Release:        1
Group:          Applications/Development
License:        GPL-3.0-or-later
URL:            https://github.com/zx97/codacom
Source0:        %{name}-%{version}.tar.bz2

Requires:       sailfishsilica-qt5 >= 0.10.9
Requires:       openssh
BuildRequires:  pkgconfig(sailfishapp) >= 1.0.2
BuildRequires:  pkgconfig(Qt5Core)
BuildRequires:  pkgconfig(Qt5Qml)
BuildRequires:  pkgconfig(Qt5Quick)
BuildRequires:  pkgconfig(Qt5Network)
BuildRequires:  pkgconfig(Qt5DBus)
BuildRequires:  desktop-file-utils

%description
SSH connection to a development machine, discovery of the OpenCode V2 service
running there, and one tab per open session: conversation, permissions, forms,
photo attachments and notifications. The GPL text is embedded in the binary
(`harbour-codacom --licence`).

%prep
%autosetup -n %{name}-%{version}

%build
%qmake5
%make_build

%install
%qmake5_install

desktop-file-install --delete-original \
    --dir %{buildroot}%{_datadir}/applications \
    %{buildroot}%{_datadir}/applications/*.desktop

%files
%{_bindir}/%{name}
%{_datadir}/%{name}
%{_datadir}/applications/%{name}.desktop
%{_datadir}/icons/hicolor/*/apps/%{name}.png
%license LICENSE

%changelog
* Fri Dec 11 2026 codacom contributors <codacom@example.org> - 0.1.2-1
- Photos are sent untouched by default and saved in the gallery (Android).
- Font size and update check in the menu.

* Sun Nov 29 2026 codacom contributors <codacom@example.org> - 0.1.1-1
- Connect again: opt out of Sailjail, whose private-bin hides ssh and
  ssh-keygen.
- Session page: remove invalid QML properties, stop the tunnel on quit.

* Wed Nov 25 2026 codacom contributors <codacom@example.org> - 0.1.0-1
- First version: SSH, opencode discovery, sessions, chat, attachments.
