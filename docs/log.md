# Documentation update log

## 2026-12-10
* **Creation**: Added a Swift export section to [iOS integration](ios-integration.md#swift-export): each ViewModel that Swift calls declares typed `viewState` and `viewEffect` properties over the new protected `stateFlow` and `effectFlow`, and overrides `emit` with its event type. Documented `stateFlow` and `effectFlow` in the [API reference](api-reference.md).
* **Update**: Renamed the first parameter of `RevolverErrorHandler.handleError` and of `ErrorHandler` from `exception` to `error`, because a suspend function parameter named `exception` stops Swift export's bridge from compiling. Updated [Error handling](error-handling.md) and the [API reference](api-reference.md).

## 2026-10-14
* **Update**: Registering a second error handler for the same exception type now throws `IllegalStateException`, as event handlers already did. Earlier versions silently replaced the handler. Updated [Core concepts](concepts.md), [Error handling](error-handling.md) and the [API reference](api-reference.md).
* **Update**: Converted `docs/` into an OKF v0.2 bundle. Each concept now has `type`, `title`, `description`, `tags`, `generated` and `sources` frontmatter, and the root [index](index.md) declares `okf_version`.
* **Update**: Checked every page against the library source. Fixed the claims about plain `class` states, duplicate error handlers and overriding the ViewModel scope. Fixed the Compose snippets that emitted events during composition, and documented sequential event processing and dropped effects in [Core concepts](concepts.md).
* **Update**: Removed sections that repeated the README across pages. The README now gives an overview and links here.

## 2026-03-18
* **Creation**: Added the first set of pages: getting started, core concepts, error handling, testing, iOS integration and API reference.
