FROM python:3.11-slim

ENV PYTHONUNBUFFERED=1 PIP_NO_CACHE_DIR=1

WORKDIR /app

COPY pyproject.toml ./
RUN pip install --no-cache-dir \
    fastapi==0.115.6 uvicorn[standard]==0.34.0 pydantic==2.10.4 pydantic-settings==2.7.0 \
    httpx==0.28.1 openai==1.59.6 langchain-core==0.3.29 \
    langgraph==0.2.60 chromadb==0.6.3 pymongo==4.10.1 \
    PyMuPDF==2.2 python-docx==1.2.0 Pillow==13.0.0 \
    rapidocr==3.10.0 onnxruntime==1.32.0

COPY src ./src
ENV PYTHONPATH=/app/src
RUN mkdir -p /app/data/chroma && useradd -m -r appuser && chown -R appuser /app
USER appuser
EXPOSE 8001
HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=5 \
  CMD python -c "import json, urllib.request; h = json.load(urllib.request.urlopen('http://127.0.0.1:8001/health', timeout=4)); assert all(h.get(k) == 'UP' for k in ('status', 'mongo', 'chroma'))" || exit 1
CMD ["python", "-m", "uvicorn", "zhiyi_ai.main:app", "--host", "0.0.0.0", "--port", "8001"]
