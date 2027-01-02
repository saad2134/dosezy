# Internal adherence risk scoring service (serving only: no pandas, numpy or scikit-learn).
FROM python:3.11-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PYTHONPATH=/app/src \
    ADHERENCE_WEIGHTS_PATH=/app/models/adherence_weights.json \
    STOCK_FORECAST_WEIGHTS_PATH=/app/models/stock_forecast_weights.json

WORKDIR /app
COPY requirements-serve.txt .
RUN pip install --no-cache-dir -r requirements-serve.txt

COPY src/adherence ./src/adherence
COPY models/adherence_weights.json models/adherence_weights.json.sha256 \
     models/stock_forecast_weights.json models/stock_forecast_weights.json.sha256 \
     ./models/

RUN useradd --system --uid 10001 --no-create-home app
USER app

EXPOSE 8000
HEALTHCHECK --interval=30s --timeout=3s --start-period=10s CMD \
  python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8000/health', timeout=2).status == 200 else 1)"

CMD ["uvicorn", "adherence.api:app", "--host", "0.0.0.0", "--port", "8000"]
