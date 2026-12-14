
import re
from dataclasses import dataclass, field
from html.parser import HTMLParser
from pathlib import Path
from typing import Any

from rag_engine.ingestion.chunker import (
    DocumentChunk,
    chunk_text,
    load_tokenizer,
)


@dataclass
class SourceDocument:
    path: str
    content: str
    source_type: str
    status: str = "active"
    metadata: dict[str, Any] = field(default_factory=dict)


SOURCE_CONFIG = {
    "resources/FAQs.md": "faq",
    "resources/UserManual.md": "user_manual",
    "docs/AlarmSystem.md": "scheduling_rules",
    "api/openapi.yaml": "api_schema",
    "website/src/pages/privacy.astro": "privacy_policy",
    "patient/android/app/src/main/java/com/example/dosezy/data/DosezyDatabase.kt":
        "database_schema",
}


class _TextExtractor(HTMLParser):
    """Extract readable text while ignoring scripts and styles."""

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.parts = []
        self.skip_depth = 0

    def handle_starttag(self, tag, attrs):
        if tag.lower() in {"script", "style"}:
            self.skip_depth += 1
        elif tag.lower() in {
            "p", "div", "section", "article", "main",
            "header", "footer", "h1", "h2", "h3",
            "h4", "h5", "h6", "li", "ul", "ol",
            "br", "tr",
        }:
            self.parts.append("\n")

    def handle_endtag(self, tag):
        if tag.lower() in {"script", "style"}:
            self.skip_depth = max(0, self.skip_depth - 1)
        elif tag.lower() in {
            "p", "div", "section", "article", "main",
            "header", "footer", "h1", "h2", "h3",
            "h4", "h5", "h6", "li", "ul", "ol",
            "br", "tr",
        }:
            self.parts.append("\n")

    def handle_data(self, data):
        if not self.skip_depth:
            self.parts.append(data)

    def get_text(self):
        text = "".join(self.parts)
        lines = [
            re.sub(r"[ \t]+", " ", line).strip()
            for line in text.splitlines()
        ]
        return re.sub(r"\n{3,}", "\n\n", "\n".join(lines)).strip()


def extract_astro_text(content: str) -> str:
    """Remove Astro frontmatter and extract readable page text."""

    content = content.lstrip("\ufeff")

    # Remove the leading Astro frontmatter block.
    if content.startswith("---"):
        parts = content.split("---", 2)
        if len(parts) == 3:
            content = parts[2]

    # Remove Astro/HTML comments.
    content = re.sub(r"<!--.*?-->", " ", content, flags=re.DOTALL)

    parser = _TextExtractor()
    parser.feed(content)
    parser.close()

    return parser.get_text()


def load_source_documents(root: Path) -> tuple[list[SourceDocument], list[str]]:
    """Load canonical documentation and versioned changelogs."""

    documents = []
    missing = []

    for relative_path, source_type in SOURCE_CONFIG.items():
        file_path = root / relative_path

        if not file_path.is_file():
            missing.append(relative_path)
            continue

        content = file_path.read_text(
            encoding="utf-8",
            errors="replace",
        )

        if file_path.suffix.lower() == ".astro":
            content = extract_astro_text(content)

        if not content.strip():
            missing.append(relative_path)
            continue

        documents.append(
            SourceDocument(
                path=relative_path,
                content=content,
                source_type=source_type,
                status="active",
                metadata={
                    "filename": file_path.name,
                    "format": file_path.suffix.lstrip("."),
                },
            )
        )

    # Discover versioned Markdown changelogs.
    changelog_dir = root / "docs" / "changelogs"

    if changelog_dir.is_dir():
        for file_path in sorted(changelog_dir.rglob("*.md")):
            content = file_path.read_text(
                encoding="utf-8",
                errors="replace",
            )

            if not content.strip():
                continue

            relative_path = file_path.relative_to(root).as_posix()

            documents.append(
                SourceDocument(
                    path=relative_path,
                    content=content,
                    source_type="changelog",
                    status="active",
                    metadata={
                        "filename": file_path.name,
                        "format": file_path.suffix.lstrip("."),
                    },
                )
            )

    return documents, missing


def ingest_sources(
    root: Path,
    tokenizer=None,
) -> tuple[list[DocumentChunk], list[str]]:
    """Load source documents and split them into token chunks."""

    if tokenizer is None:
        tokenizer = load_tokenizer()

    documents, missing = load_source_documents(root)
    all_chunks = []

    for document in documents:
        chunks = chunk_text(
            text=document.content,
            source_path=document.path,
            tokenizer=tokenizer,
        )

        for chunk in chunks:
            chunk.metadata.update({
                "source_type": document.source_type,
                "source_status": document.status,
                "filename": document.metadata["filename"],
                "format": document.metadata["format"],
            })

        all_chunks.extend(chunks)

    return all_chunks, missing
