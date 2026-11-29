---
name: android-xml-modern-ui
description: Design, implement, review, and improve modern Android user interfaces built with Java and XML layouts. Use when creating or editing Android XML layouts, drawable resources, styles, themes, Material Components, RecyclerView items, dialogs, menus, or screen-level UI. Focus on polished, consistent, responsive, accessible, and performant interfaces, especially data-rich screens such as dashboards, listings, messaging, and analytics.
---

# Modern Android XML UI Engineering (Java)

## 1. Scope and Project Compatibility

This skill is specifically for native Android applications using **Java for application logic and XML for layouts and resources**.

- Use Java (`.java`) for Android application code and XML for layouts, drawables, selectors, colors, dimensions, strings, styles, themes, and navigation resources where applicable.
- Do not introduce Kotlin (`.kt`), Jetpack Compose, or Compose-specific APIs.
- Do not migrate the project to another UI framework or programming language.
- Before editing, inspect the project structure, Gradle configuration, Android Gradle Plugin version, `minSdk`, `targetSdk`, dependencies, theme parent, and established architecture.
- Follow existing architecture and naming conventions. Do not impose a new architecture merely to complete a UI task.
- If the project already uses ViewBinding or DataBinding, follow its existing usage. Do not introduce either solely for stylistic preference.
- Prefer small, focused changes and preserve business logic, navigation, persistence, and backend integrations.
- If a request explicitly concerns a different technology stack, do not apply this skill's XML-specific implementation rules.

## 2. Design System and Material Components

### 2.1 Material Design

- Prefer Material Components for Android (`com.google.android.material.*`) when the project already uses, or can safely support, the library.
- Use appropriate components such as `MaterialToolbar`, `MaterialButton`, `MaterialCardView`, `TextInputLayout`, `TextInputEditText`, `Chip`, `ChipGroup`, `MaterialAlertDialogBuilder`, and Material navigation components.
- Do not assume that using `com.google.android.material.*` automatically makes an application Material 3. Verify the installed library version, theme parent, component attributes, and available APIs.
- Use a Material 3-compatible theme and components only when supported by the project's dependency versions and theme setup.
- Do not upgrade dependencies or change the theme parent without checking compatibility and assessing the impact on existing screens.
- Do not wrap every piece of content in a card. Use cards only when grouping, hierarchy, or interaction benefits from a distinct surface.

### 2.2 Component Selection

Choose layouts and widgets based on the actual UI structure:

- `ConstraintLayout`: suitable for complex relative positioning and responsive compositions.
- `LinearLayout`: suitable for simple horizontal or vertical sequences.
- `FrameLayout`: suitable for overlays and simple stacking.
- `CoordinatorLayout`: suitable for coordinated scrolling and app-bar behaviors when needed.
- `NestedScrollView`: suitable for a screen with a relatively small amount of vertically arranged content.
- `RecyclerView`: preferred for long, dynamic, or large data sets.
- `ConcatAdapter`: useful for combining multiple sections in a single RecyclerView.
- `ViewPager2`: suitable for swipeable pages when required.

Avoid unnecessarily deep view hierarchies, but do not force every screen into `ConstraintLayout`. Select the simplest layout that correctly expresses the design.

### 2.3 Consistent Design Tokens

- Reuse established colors, typography, dimensions, shapes, and component styles.
- Define shared values in resource files rather than duplicating values across layouts.
- Prefer semantic theme attributes and resource references over literal values.
- Use a consistent 4dp/8dp spacing rhythm where appropriate. Typical starting points are 16dp screen padding, 12dp–16dp between content groups, and 12dp–16dp card padding.
- Treat these values as guidelines, not rigid requirements. Follow the existing design system and actual content density.
- Typical corner-radius starting points: 8dp–12dp for small controls, 16dp–20dp for cards, and equal width/height for circular controls.
- Avoid excessive borders, shadows, gradients, and decorative containers. Use surface contrast and spacing to establish hierarchy.

## 3. Layout Structure and Responsive UI

- Adapt layouts to different screen widths, heights, orientations, and system font sizes.
- Avoid hardcoded screen-specific widths or positions that cause clipping on other devices.
- Use `dp` for layout dimensions and `sp` for text sizes.
- Prefer `0dp` match constraints in `ConstraintLayout` when a view should fill the space between constraints.
- Use `wrap_content` when content should determine its size.
- Use weights, guidelines, barriers, chains, and dimension resources where they make layouts more robust.
- Support long names, large prices, translated text, and missing content without overlapping other views.
- Use ellipsizing only when truncation is appropriate; do not hide essential information.
- Avoid fixed heights for text-containing controls unless justified by the design and accessibility requirements.
- Test narrow screens and increased font scaling.

### 3.1 Edge-to-Edge and Window Insets

- Inspect the application's current edge-to-edge configuration before changing it.
- Handle status-bar and navigation-bar insets using supported Android APIs and existing project conventions.
- Do not apply `fitsSystemWindows` indiscriminately as a universal fix.
- Ensure content and interactive controls are not obscured by system bars, display cutouts, or gesture-navigation areas.
- Avoid duplicate top or bottom padding when insets are already handled by the Activity or parent layout.
- Verify behavior on supported Android versions.

## 4. Visual Hierarchy and Information Density

For dashboards, finance screens, analytics, inventory, listings, and other data-rich screens:

- Establish a clear hierarchy between page title, section title, key metric, supporting label, and secondary metadata.
- Prioritize information users need to scan or act on.
- Split unrelated data points into meaningful groups instead of crowding one line.
- Use surface color, spacing, typography, and alignment before adding heavy borders.
- Use theme attributes such as `colorSurface`, `colorOnSurface`, and `colorOnSurfaceVariant` only when available in the project's theme and dependency versions.
- Use clear typography and consistent alignment for important numerical values. Consider tabular number features when supported and useful.
- Keep labels concise and visually secondary to their values.
- Use chips or badges for meaningful statuses, categories, or compact metadata—not ordinary descriptive text.
- Do not turn every text element into a badge, chip, card, or bordered label.
- A dense screen must still be scannable.

## 5. Typography and Text Resources

- Use `sp` for text sizes and support system font scaling.
- Prefer theme text appearances or shared text styles over repeating text attributes.
- Define user-facing text in `strings.xml`; do not hardcode display text in layout XML or Java.
- Define reusable dimensions in `dimens.xml` when appropriate.
- Use clear typography roles for headings, body text, captions, labels, and numerical values.
- Combine size, weight, color, and spacing to establish hierarchy.
- Ensure important text remains readable in Light and Dark themes.
- Do not truncate prices, transaction statuses, user names, or critical instructions without a deliberate UX reason.

## 6. Colors, Themes, and Dark Mode

- Do not hardcode color literals in layout XML or Java for normal UI styling.
- Use color resources and semantic theme attributes.
- Provide Light and Dark theme resources when the application supports both.
- Use `values-night` resources or the project's established theme mechanism for night-mode variations.
- Check text, icons, dividers, cards, dialogs, input fields, navigation bars, and status indicators in both themes.
- Maintain sufficient contrast for text and interactive states.
- Do not communicate status through color alone; pair color with text, iconography, or another visual cue.
- Ensure pressed, focused, selected, disabled, and error states are distinguishable.
- Avoid pure black or pure white as large surface backgrounds unless required by the established design system.

## 7. Drawables, Shapes, and Interaction States

- Use drawable resources, shape drawables, ripple foregrounds, and state-list resources for reusable visual states.
- Prefer theme-aware colors in drawable resources.
- Provide clear pressed and focused feedback for interactive elements.
- Clickable rows and cards should expose appropriate ripple or equivalent feedback.
- Use `android:foreground="?attr/selectableItemBackground"` when suitable for the view type and API level; do not apply it blindly.
- Ensure clickable areas are large enough even when visible icons are small.
- Keep icons centered and consistently sized.
- Use vector drawables or existing icon assets where appropriate. Avoid text characters or emoji as substitutes for interface icons.
- Ensure circular controls have equal width and height and a truly circular background.
- Avoid nested clickable elements unless their behavior is intentional and unambiguous.

## 8. RecyclerView and Large Data Sets

- Use `RecyclerView` for large or dynamic lists rather than creating all item views inside a `NestedScrollView`.
- Use `ListAdapter` with `DiffUtil` when suitable for efficient list updates.
- Use stable IDs only when the data model provides reliable unique identifiers and the adapter is configured correctly.
- Keep ViewHolder binding efficient. Avoid unnecessary object creation, repeated expensive formatting, and heavy work in `onBindViewHolder`.
- Load images asynchronously using the image-loading library already adopted by the project.
- Provide appropriate placeholders, error images, and image cropping.
- Avoid nesting a vertically scrolling RecyclerView inside a vertically scrolling NestedScrollView as a default pattern. It can interfere with measurement, scrolling, and recycling.
- For screens combining headers, summaries, and large lists, consider one RecyclerView with multiple view types or `ConcatAdapter`.
- If nested scrolling is genuinely required, verify measurement, fling behavior, touch handling, and performance.
- Use pagination or incremental loading when data volume requires it.
- Keep item layouts lightweight and handle empty, loading, error, and retry states.

## 9. Loading, Empty, Error, and Content States

Design relevant screen states, not only successful-content states.

- **Loading:** Use a progress indicator, skeleton/placeholder, or shimmer only when it improves continuity and is supported by the project. Do not add a shimmer dependency for a trivial operation.
- **Empty:** Explain briefly why there is no content and provide a relevant next action when appropriate.
- **Error:** Display a clear message and a retry action when retry is possible.
- **Content:** Keep data hierarchy and interactions clear.
- **Partial content:** Handle missing images, optional fields, unavailable values, and incomplete records gracefully.
- Avoid blank screens and indefinite loading indicators.
- Do not show a full-screen loading state for a small operation if a local indicator is sufficient.
- Ensure loading and error states do not cause unexpected layout jumps.

## 10. Accessibility and Usability

- Provide meaningful `contentDescription` values for informative images and icon-only controls.
- Use a null content description for purely decorative images when appropriate.
- Aim for touch targets of approximately 48dp where practical.
- Maintain readable contrast in all themes and interaction states.
- Support increased system font sizes without clipping or overlapping.
- Do not rely only on color to distinguish selected, unread, warning, success, or error states.
- Ensure focus and navigation behavior are reasonable for keyboard, switch-access, and accessibility users where applicable.
- Use labels and hints appropriately for input fields.
- Associate validation errors with the relevant input field.
- Avoid redundant announcements from duplicated content descriptions or nested clickable views.

## 11. Forms and Input Components

- Prefer Material input components such as `TextInputLayout` and `TextInputEditText` when supported by the project's Material library version.
- Provide clear labels, hints, validation messages, and error states.
- Preserve user-entered values when validation fails.
- Use appropriate input types, capitalization, autofill hints, and IME actions.
- Ensure password visibility controls clearly communicate their current state.
- Do not rely on hint text as the only field label.
- Ensure forms remain usable when the keyboard is visible.
- Scroll or adjust the layout so the focused field and primary action are not obscured.
- Do not change validation or submission logic when the request is purely visual.

## 12. Java Implementation Rules

- Write Android application logic in Java.
- Follow the existing Activity, Fragment, Adapter, ViewModel, and repository patterns already used by the project.
- Keep UI rendering and event handling separate from business and data-access logic where the current architecture supports it.
- Do not put database, network, or long-running operations on the main thread.
- Use the project's existing asynchronous approach and lifecycle-aware patterns.
- Avoid memory leaks caused by retaining Activity, Fragment, View, or Context references beyond their lifecycle.
- Observe and release UI-related resources according to the lifecycle.
- Do not create duplicate listeners or observers during repeated view creation.
- Do not introduce Kotlin-only libraries or APIs.
- Do not rewrite working Java code merely to modernize its style.

## 13. Performance and Resource Management

- Keep XML view hierarchies reasonably shallow.
- Avoid unnecessary overdraw, excessive shadows, and large layered backgrounds.
- Reuse drawable and style resources.
- Avoid repeatedly decoding large bitmaps on the main thread.
- Use the project's existing image-loading solution.
- Avoid expensive work during layout passes and RecyclerView binding.
- Use appropriate image dimensions and transformations.
- Avoid unnecessary animations on large lists or low-end devices.
- Verify scrolling smoothness and responsiveness after UI changes.
- Do not add libraries unless there is a clear requirement and compatibility has been checked.

## 14. Localization and Content Robustness

- Put user-facing text in string resources.
- Avoid concatenating translated phrases from fragments when a formatted string resource is more appropriate.
- Support Vietnamese text, diacritics, and longer translations.
- Do not assume all names, labels, or values have a fixed length.
- Format dates, times, currency, and numbers using locale-aware APIs and established project rules.
- Ensure text remains readable when values are missing or unusually long.

## 15. UI Review and Implementation Workflow

For every UI task, follow this workflow:

1. **Understand the request:** Identify the exact screen, component, state, and expected visual or behavioral result. Distinguish visual changes from functional changes.
2. **Inspect before editing:** Locate relevant XML layouts, Java classes, adapters, drawable resources, styles, themes, and navigation definitions. Inspect shared components and determine where else they are used. Check dependency and API compatibility.
3. **Identify the root cause:** Check constraints, margins, padding, weights, dimensions, gravity, visibility, state handling, and theme attributes. Do not apply arbitrary offsets to hide a structural layout problem.
4. **Plan the smallest coherent change:** Fix the root cause, reuse existing styles and resources, and avoid broad redesigns when the request is limited.
5. **Implement:** Update XML and Java only where needed. Keep resource naming and project conventions consistent. Preserve business logic and integrations.
6. **Verify:** Build using the project's configured Gradle tasks. Run relevant tests when available. Inspect affected screens and shared-component usages. Check Light/Dark themes, narrow screens, long text, empty/loading/error states, and larger font sizes when relevant. Check logs for layout inflation errors, missing resources, and runtime exceptions.
7. **Fix regressions:** If verification reveals issues, fix them and rerun relevant checks. Continue until acceptance criteria pass or a concrete blocker is identified.

## 16. Safety and Change Boundaries

- Do not delete files, resources, or existing UI flows unless explicitly required.
- Do not replace the project's theme, navigation system, architecture, or dependencies without a clear need.
- Do not change backend contracts, database schemas, authentication, or business rules for a visual-only task.
- Do not modify production data or deploy the application unless explicitly requested.
- Do not overwrite user changes or unrelated work.
- Do not claim that a build, test, or visual verification passed unless it was actually performed.
- If a requested behavior conflicts with the current component version or project configuration, explain the limitation and propose a compatible implementation.

## 17. Final Report

After completing a task, provide a concise report with:

- Screens and components changed.
- Summary of visual and functional changes.
- Files created, modified, or deleted.
- Build and test commands executed and their actual results.
- Regressions found and fixed.
- Remaining issues, limitations, or assumptions.
