Name:           harbour-codacom
Summary:        OpenCode session commander over SSH
Version:        0.1.0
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
Connexion SSH à un ordinateur de développement, découverte du service
OpenCode V2 qui y tourne, et un onglet par session ouverte : lecture,
envoi de messages, autorisations, formulaires, photos en pièce jointe et
notifications. Le texte de la GPL est embarqué dans le binaire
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
* Wed Nov 25 2026 codacom contributors <codacom@example.org> - 0.1.0-1
- Première version : SSH, découverte opencode, sessions, chat, pièces jointes.
