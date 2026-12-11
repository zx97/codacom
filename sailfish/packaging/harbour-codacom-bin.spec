# Packaging-only spec.
#
# Turns the cross-built Sailfish artefacts into an aarch64 RPM suitable for
# GitHub/GitLab releases and for `pkcon install-local`. Chum and OBS build
# from source instead, with rpm/harbour-codacom.spec.
#
# The payload is already compiled, so the BRP scripts (strip, compress,
# debuginfo, rpath checks) are skipped: the target rootfs used for packaging
# carries no binutils, and the binary is stripped before packaging. Runtime
# dependencies are still computed from the ELF headers by elfdeps, exactly like
# an OBS build.

%define debug_package %{nil}
%define __os_install_post %{nil}

Name:           harbour-codacom
Version:        0.1.2
Release:        1
Summary:        OpenCode session commander over SSH
Group:          Applications/Development
License:        GPL-3.0-or-later
URL:            https://github.com/zx97/codacom
Source0:        %{name}-%{version}.tar.gz
BuildArch:      aarch64

Requires:       sailfishsilica-qt5 >= 0.10.9
Requires:       openssh-clients

%description
SSH connection to a development machine, discovery of the OpenCode V2 service,
and one tab per session: conversation, permissions, forms, photos and
notifications. The GPL text is embedded in the binary
(`harbour-codacom --licence`).

%prep
%setup -q

%build
# Prebuilt payload (aarch64): nothing to compile here.

%install
mkdir -p %{buildroot}
cp -a usr %{buildroot}/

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
