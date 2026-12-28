# MT Manager comparison

Audit date: 2026-12-28. This is an original NovaPane implementation comparison, not a claim that NovaPane is a complete MT Manager clone. The official MT documentation was consulted; the MT APK was not downloaded or executed.

## Official references

- [MT quick start](https://mt.cc/guide/): dual-window operations, synchronization, selection, bookmarks, filters, and path jumping.
- [MT archive guide](https://mt.cc/guide/file/archive-file.html): common archive formats and incremental ZIP entry add/update/rename/delete workflows.
- [MT comparator guide](https://mt.cc/guide/file/file-comparator.html): text, DEX, ARSC, AXML, APK/ZIP, and folder comparators.
- [MT text editor guide](https://mt.cc/guide/file/text-editor.html): multi-file retention, editor history, large-text behavior, and editing options.
- [MT hex editor guide](https://mt.cc/guide/file/hex-editor.html): byte editing, search/replace, inspection, and conversions.
- [MT root guide](https://mt.cc/guide/file/root.html): root is optional for ordinary use but required for many system directories.
- [MT download page](https://mt.cc/download/): official release information; no binary was fetched.

## Current NovaPane status

| Area | MT Manager behavior documented | NovaPane status after this phase |
| --- | --- | --- |
| Dual panels | Direct copy/move between windows, extraction, and archive adds | Local copy/move, archive extraction, and local-file-to-ZIP adds are implemented. Archive-to-archive adds and folder-tree adds are not implemented. |
| Panel synchronization | Synchronize the other window and retain navigation history | Implemented for folders and archives, with per-panel history. |
| Selection and filters | Multi-select, invert, same-type, plain/regex/negated filters | Implemented through NovaPane controls; MT's swipe/range gestures are not copied. |
| Bookmarks and path jump | Path/file bookmarks and direct path jumping | Folder bookmarks and a verified **Jump to path** dialog are implemented. Individual-file bookmarks are not implemented. |
| Archives | Broad extraction/creation formats and incremental ZIP updates | ZIP/APK/JAR browsing, ZIP creation/extraction, text update, local-file add, file/folder rename/move, and delete are implemented. Other archive formats and folder-tree adds remain gaps. NovaPane rebuilds and verifies the ZIP container instead of performing incremental in-place updates. |
| Text editing | Multi-file editing with retained unsaved state, undo/redo, large-text mode, and editor options | Single-file editing, undo/redo, find/replace, encoding selection, highlighting, and JSON formatting are implemented. Multi-file retention/sidebar management, flow mode, and the full MT option set are not implemented. Text reads above 8 MB fail explicitly rather than truncating. |
| Hex editing | Editable bytes, search/replace, inspection, and Base64/hash/CRC conversions | NovaPane currently provides a read-only 64 KiB hex preview with basic search/magic detection. It is not an MT-equivalent hex editor. Hash/CRC utilities exist separately in the toolbox. |
| Comparators | Text, DEX, ARSC, AXML, APK/ZIP, and folder comparison | Text diff and recursive folder comparison are implemented. Specialized DEX/ARSC/AXML/APK comparators are not implemented; APK Lab inspection is not a comparator. |
| Root, network, plugins, signing | Optional root/system access, network and plugin workflows, advanced APK tools | Not implemented in this phase. Root-only system modification is intentionally outside the app's safety boundary. |

## Implemented and verified in this phase

- Added **Jump to path** to the explorer overflow menu.
- Added atomic ZIP/APK/JAR entry editing with path traversal protection and archive verification before replacement.
- Enabled text editing and saving for archive entries; binary archive entries open in Hex preview by default.
- Added local-file adds with collision-free entry names, archive entry rename/move (including folders), and confirmed delete.
- Added unit tests for archive updates, adds, folder moves, deletes, traversal rejection, and failed-batch rollback.
- Added emulator coverage for an archive add/edit/move/delete/read-back round trip and the path-jump UI.

## Verification

- Build CI `52331189875` at source commit `dbbcab9`: app, instrumentation-test assembly, and unit tests passed.
- Emulator smoke `52331189876`: `OK (2 tests)`, `STORAGE_OPERATIONS_OK`, `ARCHIVE_OPERATIONS_OK`, `STORAGE_BROWSE_OK`, all three public-folder markers, and `STORAGE_PATH_JUMP_OK` passed.
- Final debug APK: `artifacts/NovaPane-1.0-debug.apk`, 20,248,731 bytes, SHA-256 `526fb741a34a280e8d85d3dc564a965b6611940da200c89d89a8ae44957fa655`.

These results verify only the features listed above; they do not establish complete MT Manager parity.
