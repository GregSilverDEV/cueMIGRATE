; cueMIGRATE
; Copyright (C) 2026 Greg Silver, GSILVER Audio
; SPDX-License-Identifier: GPL-3.0-only
; Unsigned installer. Signing is a later local step.

#ifndef Payload
  #error Define Payload to the application directory.
#endif
#ifndef OutputDir
  #error Define OutputDir to the directory for the setup exe.
#endif

#define MyAppId "{{420115f0-d6ad-4bca-ba25-a0e44e7b21bd}"
#define MyAppName "cueMIGRATE"
#define MyAppVersion "1.0.0"
#define MyAppPublisher "GSILVER Audio"
#define MyAppURL "https://gsilveraudio.com/cuemigrate"
#define MyAppExeName "cueMIGRATE.exe"

[Setup]
AppId={#MyAppId}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppPublisher={#MyAppPublisher}
AppPublisherURL={#MyAppURL}
AppSupportURL={#MyAppURL}
AppUpdatesURL={#MyAppURL}
DefaultDirName={autopf}\cueMIGRATE
DefaultGroupName=cueMIGRATE
DisableProgramGroupPage=yes
OutputDir={#OutputDir}
OutputBaseFilename=cueMIGRATE-1.0.0-Windows-x64
SetupIconFile={#Icon}
UninstallDisplayIcon={app}\{#MyAppExeName}
Compression=lzma2
SolidCompression=yes
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
VersionInfoVersion=1.0.0.0
VersionInfoCompany=GSILVER Audio
VersionInfoProductName=cueMIGRATE
VersionInfoProductVersion=1.0.0
WizardStyle=modern

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Files]
Source: "{#Payload}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\cueMIGRATE"; Filename: "{app}\{#MyAppExeName}"
Name: "{autodesktop}\cueMIGRATE"; Filename: "{app}\{#MyAppExeName}"

[Run]
Filename: "{app}\{#MyAppExeName}"; Description: "Launch cueMIGRATE"; Flags: nowait postinstall skipifsilent
