; Скрипт установки TaskTrek для Windows (Inno Setup)
; Упаковывает клиент и сервер, создает ярлыки

[Setup]
AppName=TaskTrek
AppVersion=0.2.0
AppPublisher=TaskTrek
DefaultDirName={pf}\TaskTrek
DefaultGroupName=TaskTrek
OutputDir=.
OutputBaseFilename=TaskTrek-Setup-0.2.0
Compression=lzma
SolidCompression=yes
SetupIconFile=C:\project\task-trek\icon.ico
UninstallDisplayIcon={app}\icon.ico
PrivilegesRequired=lowest
ArchitecturesAllowed=x64
ArchitecturesInstallIn64BitMode=x64

[Languages]
Name: "russian"; MessagesFile: "compiler:Languages\Russian.isl"
Name: "english"; MessagesFile: "compiler:Default.isl"

[Files]
; Исполняемые файлы
Source: "C:\project\task-trek\target\release\tasktrek-pc.exe"; DestDir: "{app}"; Flags: ignoreversion
Source: "C:\project\task-trek\target\release\tasktrek-srv.exe"; DestDir: "{app}"; Flags: ignoreversion
; Токен для сервера (если требуется для автозапуска)
Source: "C:\project\task-trek\target\release\tasktrek_srv_token.txt"; DestDir: "{app}"; Flags: ignoreversion
Source: "C:\project\task-trek\icon.ico"; DestDir: "{app}"; Flags: ignoreversion

[Icons]
Name: "{group}\TaskTrek Клиент"; Filename: "{app}\tasktrek-pc.exe"; IconFilename: "{app}\icon.ico"
Name: "{group}\TaskTrek Сервер"; Filename: "{app}\tasktrek-srv.exe"; IconFilename: "{app}\icon.ico"
Name: "{group}\Удалить TaskTrek"; Filename: "{uninstallexe}"
Name: "{commondesktop}\TaskTrek Клиент"; Filename: "{app}\tasktrek-pc.exe"; IconFilename: "{app}\icon.ico"; Tasks: desktopicon

[Tasks]
Name: "desktopicon"; Description: "Создать ярлык на рабочем столе"; GroupDescription: "Дополнительные значки:"; Flags: unchecked

[Run]
; Сервер запускается сам тихо (без окна) при старте клиента — отдельно не показываем.
Filename: "{app}\tasktrek-pc.exe"; Description: "Запустить клиент TaskTrek"; Flags: nowait postinstall skipifsilent