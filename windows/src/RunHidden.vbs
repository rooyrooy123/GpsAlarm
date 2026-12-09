' Runs a PowerShell script from this folder without a console window.
' Usage: wscript.exe RunHidden.vbs <ScriptName.ps1>
Set shell = CreateObject("WScript.Shell")
folder = CreateObject("Scripting.FileSystemObject").GetParentFolderName(WScript.ScriptFullName)
shell.Run "powershell.exe -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File """ & folder & "\" & WScript.Arguments(0) & """", 0, False
