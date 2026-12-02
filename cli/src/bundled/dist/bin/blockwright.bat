@echo off
rem Starts the bundled runtime: JAVA_HOME and PATH are never consulted.
setlocal
set "APP_HOME=%~dp0.."
"%APP_HOME%\runtime\bin\java.exe" --enable-native-access=ALL-UNNAMED %BLOCKWRIGHT_OPTS% -jar "%APP_HOME%\lib\blockwright-launcher.jar" %*
exit /b %ERRORLEVEL%
