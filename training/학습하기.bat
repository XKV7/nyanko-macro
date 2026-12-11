@echo off
chcp 65001 >nul
cd /d "%~dp0"
rem 환경설치.bat 로 만든 가상환경이 있으면 그걸 사용
set "VPY=python"
if exist venv_path.txt set /p VPY=<venv_path.txt
if exist D:\nyanko-ai\tmp ( set "TMP=D:\nyanko-ai\tmp" & set "TEMP=D:\nyanko-ai\tmp" )
echo 학습 시작 - 이 폴더에 넣은 nyanko_data_*.zip 전부 사용
"%VPY%" train.py nyanko_data_*.zip
pause
