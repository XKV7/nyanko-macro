@echo off
chcp 65001 >nul
cd /d "%~dp0"
echo [1/2] 라이브러리 설치 (처음 한 번만 오래 걸림)
python -c "import torch" 2>nul || python -m pip install torch torchvision --index-url https://download.pytorch.org/whl/cu128
python -m pip install -q -r requirements.txt
echo.
echo [2/2] 학습 시작 - 이 폴더에 넣은 nyanko_data_*.zip 전부 사용
python train.py nyanko_data_*.zip
pause
