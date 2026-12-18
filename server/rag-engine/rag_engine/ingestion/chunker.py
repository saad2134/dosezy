
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from transformers import AutoTokenizer


MODEL_NAME = "sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2"

# The embedding model has a maximum sequence length of 128 tokens.
# Use a conservative chunk size to leave room for special tokens.
CHUNK_SIZE = 96
CHUNK_OVERLAP = 16
MODEL_MAX_LENGTH = 128


@dataclass
class DocumentChunk:
    content: str
    source: str
    chunk_index: int
    token_count: int
    metadata: dict[str, Any]


def load_tokenizer():
    """Load the multilingual tokenizer without automatic truncation."""
    tokenizer = AutoTokenizer.from_pretrained(MODEL_NAME)

    # Prevent silent truncation of long source documents.
    tokenizer._tokenizer.no_truncation()

    return tokenizer


def chunk_text(
    text: str,
    source_path: str,
    tokenizer,
    chunk_size: int = CHUNK_SIZE,
    overlap: int = CHUNK_OVERLAP,
) -> list[DocumentChunk]:
    """Split complete source text into overlapping token-based chunks."""

    if chunk_size <= 0:
        raise ValueError("chunk_size must be greater than zero.")

    if overlap < 0 or overlap >= chunk_size:
        raise ValueError("overlap must be between 0 and chunk_size - 1.")

    if chunk_size >= MODEL_MAX_LENGTH:
        raise ValueError(
            f"Chunk size must be less than model maximum "
            f"length ({MODEL_MAX_LENGTH})."
        )

    if not text or not text.strip():
        return []

    # Encode using the backend after explicitly disabling truncation.
    encoding = tokenizer._tokenizer.encode(
        text,
        add_special_tokens=False,
    )
    token_ids = encoding.ids

    chunks = []
    step = chunk_size - overlap

    for index, start in enumerate(range(0, len(token_ids), step)):
        chunk_ids = token_ids[start:start + chunk_size]

        if not chunk_ids:
            continue

        content = tokenizer._tokenizer.decode(
            chunk_ids,
            skip_special_tokens=True,
        ).strip()

        if not content:
            continue

        chunks.append(
            DocumentChunk(
                content=content,
                source=Path(source_path).as_posix(),
                chunk_index=index,
                token_count=len(chunk_ids),
                metadata={
                    "chunk_size": chunk_size,
                    "overlap": overlap,
                    "model": MODEL_NAME,
                    "model_max_length": MODEL_MAX_LENGTH,
                },
            )
        )

        if start + chunk_size >= len(token_ids):
            break

    return chunks
