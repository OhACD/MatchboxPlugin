# Matchbox Wiki Setup Guide

This guide explains how to set up the GitHub Wiki for this repository.

## Wiki Content Location

Wiki-ready pages are in [wiki-pages/](wiki-pages/README.md). Most are summaries that link to the current repository guides instead of duplicating them.

## Setting Up the Wiki

### Option 1: Manual Setup (Recommended)
1. Navigate to the repository Wiki tab on GitHub
2. Create a new page for each file in `wiki-pages/` except its `README.md`
3. Copy and paste the content from the corresponding `.md` file
4. Use the filename (without `.md`) as the page title

### Option 2: Bulk Import
Clone the GitHub Wiki repository separately and copy the staged pages to it:
```bash
git clone https://github.com/OhACD/MatchboxPlugin.wiki.git
for page in wiki-pages/*.md; do
  [ "$page" = wiki-pages/README.md ] || cp "$page" MatchboxPlugin.wiki/
done
cd MatchboxPlugin.wiki
git add .
git commit -m "Update wiki pages"
git push
```

## Wiki Structure

The wiki is organized as follows:

- **Home.md** — Landing page with quick links
- **Getting-Started.md** — Installation and setup instructions
- **Commands.md** — Complete command reference
- **Configuration.md** — Configuration file guide
- **Map-Makers.md** — Arena setup and packaging
- **API.md** — API overview (links to MatchboxAPI_Docs.md)
- **Contributing.md** — Contribution guidelines
- **Changelog.md** — Release history (links to CHANGELOG.md)
- **FAQ.md** — Frequently asked questions
- **Developer-Notes.md** — Developer reference
- **Production-Readiness.md** — Release checklist
- **Roadmap.md** — Future plans
- **_Sidebar.md** — Wiki navigation sidebar

## Maintaining Documentation

- **Source of Truth**: The `docs/` directory contains the canonical documentation for the repository
- **Wiki staging**: Keep pages short and link to canonical guides on the default branch (`master`)
- **When updating**: Change the canonical guide first; update wiki summaries only when their text or target changes
- **For detailed API docs**: Keep `MatchboxAPI_Docs.md` in the repository root (too detailed for wiki)
