
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from transformers import AutoTokenizer


MODEL_NAME = "sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2"

# The embedding model has a maximum sequence length of 128 tokens.
# Use a conservative chunk size to leave room for special tokens.
CHUNK_SIZE = 96
CHUNK_OVERLAP = 16
ANDROID_STRINGS_CHUNK_SIZE = 64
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


def _build_chunk(
    content: str,
    source_path: str,
    chunk_index: int,
    token_count: int,
    chunk_size: int,
    overlap: int,
) -> DocumentChunk:
    """Create a DocumentChunk with standardized chunking metadata."""
    return DocumentChunk(
        content=content,
        source=Path(source_path).as_posix(),
        chunk_index=chunk_index,
        token_count=token_count,
        metadata={
            "chunk_size": chunk_size,
            "overlap": overlap,
            "model": MODEL_NAME,
            "model_max_length": MODEL_MAX_LENGTH,
        },
    )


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
            _build_chunk(
                content=content,
                source_path=source_path,
                chunk_index=index,
                token_count=len(chunk_ids),
                chunk_size=chunk_size,
                overlap=overlap,
            )
        )

        if start + chunk_size >= len(token_ids):
            break

    return chunks


def chunk_lines(
    text: str,
    source_path: str,
    tokenizer,
    max_tokens: int = ANDROID_STRINGS_CHUNK_SIZE,
) -> list[DocumentChunk]:
    """Group non-empty lines into chunks without splitting entries mid-line."""

    if max_tokens <= 0:
        raise ValueError("max_tokens must be greater than zero.")

    if max_tokens >= MODEL_MAX_LENGTH:
        raise ValueError(
            f"max_tokens must be less than model maximum "
            f"length ({MODEL_MAX_LENGTH})."
        )

    lines = [line.strip() for line in (text or "").splitlines() if line.strip()]
    if not lines:
        return []

    chunks: list[DocumentChunk] = []
    buffer: list[str] = []

    def flush_buffer() -> None:
        if not buffer:
            return
        content = "\n".join(buffer)
        token_ids = tokenizer._tokenizer.encode(
            content,
            add_special_tokens=False,
        ).ids
        chunks.append(
            _build_chunk(
                content=content,
                source_path=source_path,
                chunk_index=len(chunks),
                token_count=len(token_ids),
                chunk_size=max_tokens,
                overlap=0,
            )
        )
        buffer.clear()

    for line in lines:
        line_ids = tokenizer._tokenizer.encode(
            line,
            add_special_tokens=False,
        ).ids

        if len(line_ids) > max_tokens:
            flush_buffer()
            sub_overlap = min(CHUNK_OVERLAP, max_tokens // 4)
            for sub_chunk in chunk_text(
                text=line,
                source_path=source_path,
                tokenizer=tokenizer,
                chunk_size=max_tokens,
                overlap=sub_overlap,
            ):
                sub_chunk.chunk_index = len(chunks)
                chunks.append(sub_chunk)
            continue

        candidate = "\n".join([*buffer, line])
        candidate_ids = tokenizer._tokenizer.encode(
            candidate,
            add_special_tokens=False,
        ).ids

        if buffer and len(candidate_ids) > max_tokens:
            flush_buffer()

        buffer.append(line)

    flush_buffer()
    return chunks
