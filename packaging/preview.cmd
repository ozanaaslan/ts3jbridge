@echo off
rem Shows modules in a small stand-in for the TeamSpeak window: preview.cmd my-widget.js
"%~dp0jre-win64\bin\java.exe" --add-exports=java.desktop/sun.awt=ALL-UNNAMED --add-exports=java.desktop/sun.awt.windows=ALL-UNNAMED --enable-native-access=ALL-UNNAMED -cp "%~dp0lib\*;%~dp0lib\qt\*;%~dp0lib\js\*" com.github.ozanaaslan.ts3jbridge.qt.Preview %*
if errorlevel 1 pause
