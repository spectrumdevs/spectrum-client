# Spectrum Client Code of Conduct

This guide sets the coding standards for contributions to Spectrum Client.

## Scope and implementation

- Make the smallest change that fully solves the problem. Follow it through every affected caller and preserve behavior outside the scope of the change.
- Fix bugs where they originate. If two features break because a shared method is wrong, fix the method. Keep cleanup limited to what the fix needs.
- Add an option, configuration setting, or abstraction when a concrete use calls for it. Start with a concrete class and introduce an interface when a caller needs a shared contract.
- Extract shared code when it represents one rule that its callers should always change together. Similar-looking code can belong to features that need to evolve independently.

## Packages and classes

- Use the nearest comparable feature as a guide when placing a supporting class. Packages such as `command`, `event`, `config`, `mixin`, and `ui` are useful starting points.
- Under `module.impl`, keep the registry in its category package. A single-class module goes in `<category>.modules`, as in `movement.modules.Flight`. A module with several classes gets its own package there, as in `combat.modules.spearkill`.
- A small behavior can live directly in a mixin. As it grows, move it into the feature that owns it and have the mixin call it.
- Put constants and fields first, constructors next, and methods after them. Keep related methods together. Give fields and methods the narrowest visibility their callers need, and expose behavior through methods where practical.

## Java formatting

- Indent with four spaces per level. Put opening braces on the same line as the class, method, or control statement. Use braces around control-statement bodies, with one exception: a lone early `return`, `continue`, or `break` may omit them.
- Wrap a line when it becomes hard to read. For a call that spans several lines, indent the continuation lines and keep related short arguments together.
- Use one blank line between distinct steps in a method. Keep statements that perform the same step together.
- Use explicit imports. Remove unused imports and sort alphabetically within each group.

## Naming and readability

- Use `PascalCase` for types, `camelCase` for methods and variables, `UPPER_SNAKE_CASE` for constants, and lowercase package names. Give booleans names that read as predicates, such as `isVisible`, `hasFocus`, or `canRender`.
- Name a class for its job. `KeybindRegistry` tells a reader where keybinds are registered. `HudRenderer` tells them where drawing happens.
- Write explicit types for local variables. Use `final` wherever practical while keeping the logic straightforward.
- Use early returns for conditions that rule out work. Choose a loop or a stream based on which makes the operation easier to follow.
- Comment on decisions the code can’t explain, such as why a Minecraft quirk requires a particular call order. For a known limitation, describe the limit and what would justify revisiting it.

## Setting names

- Use title case for setting labels. Capitalize the first and last words and all major words, as in `Blocks Only`, `Disable on Hit` and `Return to Start`.
- Keep names short and clear within their module and group. Under `Knockback`, use `Horizontal` and `Vertical`.
- Use familiar abbreviations such as `FOV`, `CPS`, `Min Distance` and `Max Distance`. Avoid cryptic shorthand such as `H` and `V`.
- Name toggles so players can tell what enabling them does. Short labels like `Border` and `Blocks Only` work when the effect is obvious. When both forms sound natural, favor an action such as `Ignore Teammates`.

## Setting groups and order

- Keep core settings in `General`, even for visual modules. Reserve `Render` for separate visual effects and overlays, such as Backtrack's position ghost.
- Add custom groups only when a large module has distinct sets of controls that are easier to scan together, as in Aura.
- Put the primary mode first, followed by core controls and then optional restrictions. Place dependent settings directly below the control that reveals them.
- Choose the first single-choice enum carefully. The HUD module list displays its value unless the module supplies a custom status.

## Module and setting descriptions

- Give every module and setting a description. Use sentence case and omit trailing punctuation.
- Keep descriptions short, clear and direct. Include extra detail only when needed to understand the feature.
- Start module descriptions with an imperative verb and explain the module's overall purpose. For example, `Fly freely` or `Prevent walking off ledges`.
- Write setting descriptions as short phrases explaining what the setting controls. For example, `Horizontal knockback multiplier` or `Delay between placements in ticks`.
- Avoid filler, repetition and implementation details. Use consistent Minecraft terminology and preserve proper names.

## Dependencies and logging

- Before adding a library, check whether project code, the Java standard library, the platform, or an installed dependency already solves the problem. Get maintainer approval before adding a new library.
- Remove temporary debug output before review. Ask a maintainer before adding permanent logging.

## Verification and review

- Discuss substantial features and architectural changes with a maintainer before starting. Small fixes can go straight to a pull request.
- Exercise the changed behavior the way a player would use it. For a reproducible bug, reproduce it before the fix, repeat the same steps afterward, and report the steps and result.
- For a HUD change, build the client, check the result in-game, and include a screenshot or clip showing the change.
- Keep each pull request focused on one change. Briefly explain what changed, why, and how you verified it.
- Use Conventional Commits for commit messages, for example `fix(hud): correct scaling`.
