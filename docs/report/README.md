# Project report assets

- English source: [`../fixhere-report.md`](../fixhere-report.md).
- Submission PDF: exported separately, 24 pages including cover and contents; not included in this public source tree.
- `diagrams/`: five editable PlantUML sources and generated SVGs.
- `screenshots/`: cropped presentation images and the newly captured Swagger operation.
- `evidence/checks.md` and `checks.json`: current local verification commands, environment and results.
- `evidence/document-checks.json`: page count, document validation and source/PDF hashes.
- `evidence/persistence.json`: restart/data comparison.
- `evidence/openapi.json`: generated specification from the current isolated service.
- `evidence/screenshots.json`: source paths and crop coordinates.
- `evidence/commits/`: six full commit-change exports, produced with `git show --format=fuller --stat --patch <commit>`.

The implementation baseline is `6344160f8336db56978442a62757fda6e1559fb9`. The report and its new assets are a documentation increment on top of that commit. The public Markdown omits member names, student numbers and contact details. Submission PDFs are maintained separately. Saved commit exports retain the author metadata already present in the public Git history.

## Editing and figures

The Markdown contains `<!-- page -->` separators and HTML figure blocks to retain the compact page layout. Screenshot text stays in the application's original language; the surrounding explanation and captions are English. The report reuses the existing presentation's AI panel rather than making a new provider request. The presentation draft identifies that panel as a real-model capture. The older `docs/ai4se/evidence/reporting-ai.png` is not used as a real-model result.

Regenerate diagrams from the repository root:

```sh
plantuml -tsvg -charset UTF-8 'docs/report/diagrams/*.puml'
```

Each figure is checked against repository behavior. The architecture shows the external TLS proxy separately from Compose; the database figure uses physical tables, not the conceptual domain model. Data-model edges show selected physical foreign keys. Full schema details remain in the Flyway migrations.

## PDF production

The PDF was generated locally from the Markdown and SVG/PNG assets with the already installed `marked` renderer and frontend Playwright/Chromium. No dependency was added or upgraded. Each explicit Markdown page is a separate A4 section; the text is searchable and the design diagrams remain vector images. Browser printing supplies page numbers.

The editable renderer is `docs/report/render.mjs`. It uses the installed frontend Playwright package, an existing `marked` ES module, and the `pdfinfo`/`pdftotext` commands. Pass the path to that module without adding a project dependency:

```sh
MARKED_MODULE=/path/to/marked/lib/marked.esm.js node docs/report/render.mjs
```

The renderer prints to a temporary PDF and checks image loading, page bounds, the 25-page limit and per-page headings before replacing the submission PDF. Temporary HTML and layout measurements stay under the system temporary directory. The PDF outline supplies navigation; contents entries and repository paths remain readable text rather than machine-specific file links. After filling team fields, regenerate the PDF and review its pagination.

## Submission

Put the report PDF in the documents folder. Keep the report source, diagrams, AI4SE records and evidence directory with the source-code folder so the evidence paths and saved commit changes remain available. The presentation PDF and final ZIP are outside this documentation task.
