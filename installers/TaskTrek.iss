#define MyAppName "TaskTrek"
#define MyAppVersion "0.3.0"
#define MyAppPublisher "TaskTrek"
#define MyAppExeName "tasktrek-pc.exe"

[Setup]
AppId={{8F4A3C21-9D77-4E2B-B1A6-5C0E7F2D9A44}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppPublisher={#MyAppPublisher}
DefaultDirName={autopf}\TaskTrek
DefaultGroupName=TaskTrek
OutputDir=C:\project\task-trek\installers
OutputBaseFilename=TaskTrek-{#MyAppVersion}-setup
SetupIconFile=C:\project\task-trek\icon.ico
UninstallDisplayIcon={app}\icon.ico
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
ArchitecturesAllowed=x64compatible

[Languages]
Name: "russian"; MessagesFile: "compiler:Languages\Russian.isl"
Name: "english"; MessagesFile: "compiler:Default.isl"

[Files]
Source: "C:\project\task-trek\target\release\tasktrek-pc.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "C:\project\task-trek\target\release\tasktrek-srv.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "C:\project\task-trek\target\release\tasktrek_srv_token.txt"; DestDir: "{app}"; Flags: ignoreversion
Source: "C:\project\task-trek\icon.ico"; DestDir: "{app}"; Flags: ignoreversion

[Icons]
Name: "{group}\TaskTrek"; Filename: "{app}\{#MyAppExeName}"; IconFilename: "{app}\icon.ico"
Name: "{group}\TaskTrek Сервер"; Filename: "{app}\tasktrek-srv.exe"; IconFilename: "{app}\icon.ico"
Name: "{autodesktop}\TaskTrek"; Filename: "{app}\{#MyAppExeName}"; IconFilename: "{app}\icon.ico"; Tasks: desktopicon

[Tasks]
Name: "desktopicon"; Description: "Создать ярлык на рабочем столе"; GroupDescription: "Дополнительные значки:"

[Run]
; Сервер запускается сам тихо (без окна) при старте клиента — отдельно не показываем.
Filename: "{app}\{#MyAppExeName}"; Description: "Запустить TaskTrek"; Flags: nowait postinstall skipifsilent
