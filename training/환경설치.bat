@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"
echo ============================================
echo   냥코 매크로 AI 학습 환경 설치
echo   (D 드라이브가 있으면 D에 설치 - C 용량 절약)
echo ============================================
echo.

rem ── 1. 설치 위치: D 드라이브 우선 ──
if exist D:\ (
    set "BASE=D:\nyanko-ai"
) else (
    set "BASE=%USERPROFILE%\nyanko-ai"
)
echo [1/5] 설치 위치: %BASE%
if not exist "%BASE%" mkdir "%BASE%"
rem pip 캐시·임시 파일도 같은 곳에 (C 드라이브 안 씀)
set "PIP_CACHE_DIR=%BASE%\pip-cache"
set "TMP=%BASE%\tmp"
set "TEMP=%BASE%\tmp"
if not exist "%TMP%" mkdir "%TMP%"

rem ── 2. 파이썬 확인 (없으면 winget으로 설치) ──
set "PY="
where py >nul 2>nul && set "PY=py -3"
if not defined PY ( where python >nul 2>nul && set "PY=python" )
if not defined PY (
    echo [2/5] 파이썬이 없어서 설치할게...
    winget install -e --id Python.Python.3.12 --accept-source-agreements --accept-package-agreements
    echo 파이썬 설치가 끝나면 이 창을 닫고 환경설치.bat 를 다시 실행해줘.
    pause
    exit /b
)
echo [2/5] 파이썬:
%PY% --version

rem ── 3. 가상환경 ──
if not exist "%BASE%\venv\Scripts\python.exe" (
    echo [3/5] 가상환경 만드는 중...
    %PY% -m venv "%BASE%\venv"
) else (
    echo [3/5] 가상환경 이미 있음
)
set "VPY=%BASE%\venv\Scripts\python.exe"
"%VPY%" -m pip install --upgrade pip -q

rem ── 4. PyTorch (RTX 50 시리즈 = CUDA 12.8 빌드) + 나머지 ──
echo [4/5] PyTorch 설치 중 (약 3GB, 처음 한 번만 오래 걸림)...
"%VPY%" -m pip install torch torchvision --index-url https://download.pytorch.org/whl/cu128
"%VPY%" -m pip install -r requirements.txt -q

rem ── 5. GPU 확인 ──
echo [5/5] GPU 확인:
"%VPY%" gpu_check.py

rem 다른 스크립트가 쓰도록 위치 저장
> venv_path.txt echo %VPY%
echo.
echo 끝! 이제 학습하기.bat 로 학습할 수 있어.
pause
