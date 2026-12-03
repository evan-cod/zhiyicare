from __future__ import annotations

from fastapi import APIRouter

from zhiyi_ai.application.dependencies import get_container

router = APIRouter(tags=["health"])


@router.get("/health")
async def health():
    container = get_container()
    return {
        "status": "UP",
        "mongo": "UP" if await container.mongo.ping() else "DOWN",
        "chroma": "UP" if container.vectors.healthy() else "DOWN",
        "model": container.settings.llm_model,
        "embedding": container.settings.embedding_model,
    }


@router.get("/health/live")
async def live():
    return {"status": "UP"}
