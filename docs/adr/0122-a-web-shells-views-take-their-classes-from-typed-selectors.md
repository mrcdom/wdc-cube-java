# 0122. A web shell's views take their classes from typed selectors

- **Date:** 2026-12-28
- **Status:** Accepted

## Context

A web shell styles its views with class names. Written as strings, nothing ties a name to its rule:

- a misspelled class draws an unstyled element, with no error;
- a renamed rule leaves its users behind;
- a class defined in one module and used by another works only because every stylesheet ends up in one bundle.

The Store's React shell (`remote.shell.react`) solves this with a pattern of its own: a `GlobalSel`, a sel and a Sass
sheet per module, BEM names with the application's prefix. No record said what its rules were, or why. An application
built on the framework had to read them out of the shell's code, and decide on its own what the code left open:

- who owns the utilities;
- what happens when a module's key equals a global one;
- how a view picks a class at run time;
- whether a view may use another module's classes;
- the order of the sheets;
- how to keep the sheets and the sels in step.

The shell's code also showed what goes wrong when nothing checks:

- `receipt-sel.ts`'s `totalRow` silently hid `GlobalSel`'s;
- the home module and the page's utilities both defined the navbar and the tabs;
- some classes had a rule but no sel, and some had a sel but no rule;
- a view wrote a utility in a string;
- one name broke BEM (`wdc-alert--error__icon`, an element after a modifier).

## Decision

A web shell's views take every class from a typed selector map, a **sel**.

- **The sheets are Sass, one per module, beside its views.**
  - A module is a folder of views (`views/cart/`); its sheet is `cart.scss`, and its sel is `cart-sel.ts`.
  - The page's own styles are `scss/app.scss`, which uses the shared components (`_components.scss`), the
    utilities (`_utilities.scss`) and the third-party components' settings (`_swc.scss`).
- **The names are BEM, with the application's prefix** (`wdc-` for the Store):
  - `wdc-<block>__<element>--<modifier>`; a modifier comes last (`wdc-tab-nav__item--active`);
  - a sheet nests its block with `&__` and `&--`;
  - a block is defined in one sheet only;
  - the utilities have no prefix (`flex-col`, `gap-12`, `text-secondary`).
- **The utilities are each application's own.** The framework ships no styles: what draws the views belongs to each
  view technology, as the scopes already say.
  - The generic part is the Store's `_utilities.scss`: display, flex, gaps, spacing, sizing, typography, borders,
    background, position, cursor, transitions and the responsive classes. An application starts from a copy of it,
    over its own custom properties.
  - What is the Store's own is in its `_components.scss`: the alerts, the empty state, the logo box, the cart's
    badge, the login's circles, the page and the card, and the tones of white over the brand's gradient.
- **`GlobalSel` (`global-sel.ts`) is the page's sel:** the utilities and the shared components.
  - Its utility keys are the class in camel case: `flexCol`, `gap12`.
  - Its component keys name their block: `tabItemActive`, `cardHeaderTitle`.
- **A module's sel is made with `moduleSel`**, which adds the module's classes to `GlobalSel`.
  - Its keys are the element: `emptyIconBox` for `wdc-cart__empty-icon-box`.
  - A key `GlobalSel` already has is a type error: `moduleSel` types such a key as `never`. Such a key takes the
    module's block (`receiptTotalRow`).
  - The sel imports the module's sheet, so whatever uses the sel loads the sheet.

  ```ts
  import { moduleSel } from "@root/global-sel"

  import "./cart.scss"

  const CartSel = moduleSel({
    emptyIconBox: "wdc-cart__empty-icon-box",
    footerTotal: "wdc-cart__footer-total",
  })

  export default CartSel
  ```

- **A view writes only sel keys.**
  - It imports its module's sel as `Sel`, and writes `className={Sel.footerTotal}` or
    `className={clsx(Sel.flexCol, Sel.gap12)}`.
  - Only classes others put on the page are written as text: the icon font's (`bi bi-cart3`).
  - A class picked at run time comes from a typed map of sel keys, never from a template string:

    ```ts
    const TONES = { success: Sel.alertSuccess, error: Sel.alertError } as const
    <div className={TONES[tone]}>
    ```

- **A view may use another module's classes** by importing that module's sel under its name (`CartSel`). The import
  says so, and it also loads that module's sheet. A class several modules use is a shared component instead: it moves
  to `_components.scss` and its key to `GlobalSel`.
- **The sheets come in a fixed order, and a later rule wins a tie:**
  1. the page's styles, which `index.html` links, so they arrive before any script:
     1. the shared components;
     2. the utilities, which adjust a component in place (`clsx(Sel.cardPanel, Sel.mb16)`);
     3. the third-party components' settings;
  2. each module's sheet, as its sel loads it.

  So a utility overrides a shared component, and a module overrides both. An application with a UI kit of its own
  puts the kit first, before the page's styles.
- **A test guards the rest** (`test/selectors.test.mjs`, `node --test` with the shell's Sass):
  - every class a sheet defines is in a sel;
  - every class a sel names is in a sheet;
  - no source names a prefixed class in a string, and no `className` literal holds a class but the icon font's;
  - only the sels import stylesheets.

## Consequences

- A misspelled or removed class is a type error. A module key that would hide a global one is a type error too, in
  the editor and in the typecheck the CI runs. A rule with no sel, or a sel with no rule, fails the guard, which the
  CI runs with the shell's other tests.
- What the guard found in the Store is fixed:
  - the navbar and the tabs are defined only in `home.scss`, with their keys in `home-sel.ts`;
  - the unused global `wdc-total-row` is gone, so the receipt's `totalRow` hides nothing;
  - the alerts are `wdc-alert-error` and `wdc-alert-success`, two blocks;
  - the classes with no sel and the keys with no rule are removed, along with the white overlays, gradients and blue
    shadow nothing used;
  - `HomeView` takes `textBase` from its sel.
- The shared components now come before the utilities. No element of the Store combines a shared component with a
  utility that sets the same property, so nothing on screen changes.
- An application copies the generic utilities once and owns them from then on: it renames, adds and drops what it
  wants, over its own custom properties.
- The TeaVM shell (`teavm.commons`, `SelUtility` and `SelComponents`) follows the same idea in Java, with its own copy
  of the utilities, and no guard.

## Alternatives considered

- **The utilities as a framework package** (`wdc-cube-java-styles`, with a `UtilitySel` `GlobalSel` spreads). Nothing
  would be copied, but the framework would take on a CSS library: a version, its names, and a contract of custom
  properties each application maps its own onto.
- **The spread and a guard test for the shadowed keys.** It works, but a shadowed key shows up only when the tests
  run; `moduleSel` shows it as the key is typed.
- **CSS modules.** They give typed, unique names too, but the bundler renames every class. The names in the page
  would no longer be the ones the sheets and the other shells (TeaVM) use, which is what a developer reads in the
  browser's inspector.
