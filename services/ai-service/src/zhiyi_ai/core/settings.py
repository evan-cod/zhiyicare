"""运行配置；密钥只从环境变量读取。"""

from __future__ import annotations

from functools import lru_cache

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_prefix="ZYAI_", env_file=".env", extra="ignore")

    llm_base_url: str = "https://dashscope.aliyuncs.com/compatible-mode/v1"
    llm_api_key: str = ""
    llm_model: str = "qwen4-max"
    llm_timeout_seconds: float = Field(default=90.0, gt=0)
    llm_max_retries: int = Field(default=2, ge=0)

    embedding_base_url: str = "https://dashscope.aliyuncs.com/compatible-mode/v1"
    embedding_api_key: str = ""
    embedding_model: str = "text-embedding-v4"
    embedding_dimensions: int = Field(default=1024, gt=0)
    embedding_batch_size: int = Field(default=8, gt=0)

    mongo_uri: str = "mongodb://127.0.0.1:27017"
    mongo_db: str = "zhiyiyunhu"
    chroma_path: str = "./data/chroma"
    chroma_collection: str = "care_sop"

    java_base_url: str = "http://127.0.0.1:8080"
    java_service_token: str = "local-dev-service-token"
    java_timeout_seconds: float = Field(default=20.0, gt=0)

    retrieval_top_k: int = Field(default=5, gt=0)
    conversation_history_turns: int = Field(default=6, gt=0)
    answer_max_tokens: int = Field(default=4096, gt=0)

    report_concurrency: int = Field(default=2, gt=0)
    report_lease_seconds: float = Field(default=300.0, gt=0)
    report_heartbeat_seconds: float = Field(default=30.0, gt=0)
    report_recovery_interval_seconds: float = Field(default=15.0, gt=0)
    report_max_runs: int = Field(default=3, gt=0)
    report_max_files: int = Field(default=10, gt=0)
    report_max_file_bytes: int = Field(default=20 * 1024 * 1024, gt=0)
    report_max_total_bytes: int = Field(default=60 * 1024 * 1024, gt=0)
    report_pdf_max_pages: int = Field(default=30, gt=0)
    report_max_total_chars: int = Field(default=60_000, gt=0)

    chat_lease_seconds: float = Field(default=180.0, gt=0)
    chat_heartbeat_seconds: float = Field(default=30.0, gt=0)
    chat_recovery_interval_seconds: float = Field(default=30.0, gt=0)
    recovery_batch_size: int = Field(default=100, gt=0)

    callback_max_attempts: int = Field(default=8, gt=0)
    callback_retry_base_seconds: float = Field(default=5.0, gt=0)
    callback_retry_max_seconds: float = Field(default=300.0, gt=0)

    document_max_chars: int = Field(default=200_000, gt=0)
    ocr_enabled: bool = True
    ocr_dpi: int = Field(default=180, ge=72, le=240)
    ocr_max_pixels: int = Field(default=20_000_000, gt=0)
    ocr_timeout_seconds: float = Field(default=120.0, gt=0)
    ocr_min_confidence: float = Field(default=0.55, ge=0, le=1)


@lru_cache
def get_settings() -> Settings:
    return Settings()
