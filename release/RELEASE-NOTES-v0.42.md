# ModyNOW v0.42

- Tablet controller lag / double-click fix attempt: input events no longer trigger Compose recomposition churn on the main thread, frame-generation render thread no longer outranks input dispatch, stats overlay updates once per second.
- New diagnostic: evage=last/max ms shows controller event age at dispatch, separating device delivery lag from app send lag.
