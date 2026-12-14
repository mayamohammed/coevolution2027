@echo off
setlocal
pushd "%~dp0\..\.." || exit /b 1

where javac.exe >nul 2>&1
if errorlevel 1 (
    echo JDK not found. Install JDK 21 and add its bin folder to PATH. 1>&2
    popd
    exit /b 2
)
where mvn.cmd >nul 2>&1
if errorlevel 1 (
    echo Maven not found. Add the Maven bin folder to PATH. 1>&2
    popd
    exit /b 2
)
python.exe -c "import sys, venv; sys.exit(sys.version_info < (3, 12))" >nul 2>&1
if errorlevel 1 (
    echo Python not found or too old. Install Python 3.12 or 3.13 x64 and add it to PATH. 1>&2
    popd
    exit /b 2
)

call mvn -B -f pom.xml -pl java/gui -am install
if errorlevel 1 goto end
call mvn -B -f java/gui/pom.xml javafx:run
:end
set "result=%errorlevel%"
popd
exit /b %result%
