# Vape 4.21 Recovery — Deobfuscation Map / Report

Scope: `src/main/java` of the recovered Java layer (the `native/` tree is
clean, non-obfuscated C). This document is a map, not a patch set: it does not
modify code. Line numbers refer to the tree as it stands now.

Caveat: this is source recovered from a commercial obfuscated sample
(`VAPE421-RECONSTRUCTION.json`). Some "obfuscation" below is actually
decompiler/CFR fallout, and some names were already reconstructed by the
recovery project. They are separated in §5 so you do not waste time "fixing"
artifacts that are meaningless.

---

## 1. Census

| Signal | Count | Meaning |
| --- | --- | --- |
| Java files | 2,938 | total tree |
| Java lines | ~242,000 | total tree |
| Method decl lines | 21,028 | `(public|private|protected) ... name(` |
| Single-letter method decls | ~6,975 (~33%) | obfuscated method names (`u()`, `d()`, `n()`) |
| `$`-containing identifier refs | 5,611 | mangled accessor / nested names |
| `XxxSwitchMap` files | 18 | Java-compiler synthetic enum-switch maps (not obfuscation) |
| `lambda$...` refs | many | javac synthetic lambda methods (not obfuscation) |
| Files with opaque-predicate machinery | 14 | real control-flow obfuscation (§3) |
| Files with `obfuscationComponents` junk | 11 | dead store / init junk (§4) |
| Third-party source roots | 0 | javassist/asm excluded; shaded at build time |

---

## 2. Layer 0 — identifier renaming (the bulk of the noise)

### 2.1 Single-letter method/field names

Most UI and wrapper base classes use single-letter names where the original
sample obfuscated every method. Example: `GuiComponentContract`
(`ui/click/component/GuiComponentContract.java`) — the contract every UI
component implements:

```java
public interface GuiComponentContract {
    public static final double t = 110.0;          // ? default width
    public static final ThemeColors J = ThemeColors.J;
    public static final double p = 20.0;           // ? default height
    default public void F() {}
    default public double x() { return 0.0; }      // ? default x offset
    default public void H() {}
    public void K(double v);                       // setter
    public double G$src$D$1b2f02a();               // getX()
    public double n();                             // getY()
    public boolean V$src$Z$1xhop3l();              // isVisible()?
    public double L();                             // getWidth()
    public double A();                             // getHeight()?
    public void S(double v); public void Y(double v); public void o(double v);
}
```

Renaming these is safe *only* once usage is read per method; the same letter
(`d`, `u`, `A`, `n`, `L`) is reused for different meanings in different
classes — there is no global letter→meaning table.

### 2.2 The constant-holder pattern (theme colors)

Neighbouring UI classes reference a palette through an inherited static field:

```java
// friend/ui/CurrentPartyPanel.java:149
this.partyNameLabel = new TruncatedTextComponent("", "...", 48.0, 0.8,
        CurrentPartyPanel.J.A, true);   // J.A = text color
// friend/ui/CurrentPartyPanel.java:184
GuiRenderPrimitives.d(..., CurrentPartyPanel.J.m.brighter());  // J.m = surface color
```

`CurrentPartyPanel.J` is not declared in `CurrentPartyPanel`; it is the
inherited static field `GuiComponentContract.J = ThemeColors.J`
(`ui/theme/ThemeColors.java:17`). `ThemeColors` holds ~40 colors under
single-letter fields (`A..Z`, lowercase). Themes are de-obfuscatable directly
from the RGB values — see §6 Table 1.

### 2.3 `$src$` mangled accessors — partially reversible

Names of the form `G$src$D$1b2f02a()` / `V$src$Z$1xhop3l()` /
`j$src$Lgg_vape_ui_click_frame_FrameHeaderComponent_$175vsfc()` are
getter-style accessors whose suffix encodes the original structure:

```
<Prefix>$src$<JvmType>$<hash>
  Prefix  = G (get), V (boolean/is), j (lowercase, arbitrary)
  JvmType = D (double), Z (boolean), L<pkg>_<Class> (reference type)
```

So `G$src$D$1b2f02a()` = "get <double>", `V$src$Z$1xhop3l()` = "boolean
getter", `j$src$Lgg_vape_ui_click_frame_FrameHeaderComponent_$175vsfc()` =
returns an object of `FrameHeaderComponent`. The hex tail is a dedupe hash.
A mechanical renamer can reduce these to `getX()/getY()/getW()/getH()/isX()`
per class after human confirmation of semantics.

---

## 3. Layer 1 — opaque predicates (control-flow obfuscation)

14 files carry the pattern; the canonical one is `Vape.java`. `Vape` keeps a
"seed" counter (`Vape.java:102`) and methods read it and branch:

```java
// Vape.java:189 loadMappings()
int opaqueSeed = Vape.getOpaqueState();      // seed = current counter
MappedClasses.p();
mappingsLoaded = true;
int opaqueBranch = opaqueSeed;
if (opaqueBranch != 0) {                     // runtime-false (state starts 0)
    this.traceStep(19);
    if (this.forgeAbsent && ForgeVersion.MC_26_1.v()) { ... }
    MappingProfileSnapshotRegistry.X();
    RuntimeNameMappingRegistry.initializeRegistry();
    ...
    Vape.setOpaqueState(++opaqueBranch);
    return;
}
this.traceStep(19);                          // this branch really runs
this.mapper = new Mapper();
this.mapper.loadMappings();
...
if (GuiComponent.getLegacyComponentState() == null) {
    Vape.setOpaqueState(++opaqueBranch);     // keeps counter consistent
}
```

Observed structure: the obfuscator **duplicates** a block of real logic into
both arms of the impossible branch (`!= 0` vs `== 0`), with small differences
(one arm also calls `RuntimeNameMappingRegistry.initializeRegistry()`). Since
`opaqueState` starts at 0 and is only mutated locally, the `!= 0` arm is
dead at runtime.

Deobfuscation recipe per method:
1. Pick the arm that runs when the counter equals its pre-method value
   (typically the `== 0` / `<= 0` arm).
2. Delete the other arm, the seed/branch locals, and any
   `setOpaqueState(++...)` bookkeeping left after the merge.
3. Where the two arms differ functionally, diff them and keep the correct one
   (or both call-sites) rather than a single copy — the sample duplicated
   work, don't assume it is identical.

Files involved (all carry the same machinery, load-bearing branches differ):

```
Vape.java                         (14 refs)  account/LicenseManager.java  (7)
account/auth/YggdrasilAuthenticateResponse.java (9)  api/ApiHttpClient.java (8)
api/PublicProfileApi.java         (8)  asm/helper/DescUtils.java (9)  asm/helper/Local.java (8)
asm/matcher/ClassNodeCache.java   (8)  asm/matcher/InstructionSequenceMethodMatcher.java (9)
asm/transform/ClassTransformer.java (3)  asm/transform/impl/PlayerControllerMPTransformer.java (9)
mapping/JavassistMappingTask.java (3)  module/SubModule.java (3)
module/utility/inventory/HotbarSlotRuleEditorComponent.java (3)
```

(`LicenseManager` stores its counter as `int[] opaqueState`
(`account/LicenseManager.java:11`) — same pattern, array wrapper.)

---

## 4. Layer 2 — dead store / junk static-init obfuscation

11 files carry a `static GuiComponent[] obfuscationComponents` plus a static
initializer that can never fire meaningfully:

```java
// friend/ping/PingMarker.java:182
static {
    if (PingMarker.getObfuscationComponents() != null) {
        PingMarker.setObfuscationComponents(new GuiComponent[1]);
    }
}
```

The getter/setter/field are never read for a real value; the `if(x!=null)` is
always false at class-init. This is the obfuscator's trick of injecting a
type that forces the decompiler to emit a confusing static block. Removal is
safe after confirming zero meaningful reads (grep showed only the field,
getter, setter, and this block in each file).

Files: `friend/ping/PingMarker.java`, `friend/ui/CurrentPartyPanel.java`,
`friend/ui/DirectFriendChatSender.java`,
`friend/ui/OnlineActivitySettingsFrame.java`,
`friend/ui/OnlineChatInputComponent.java`,
`friend/ui/OnlinePlayerPreviewSettingsFrame.java`,
`friend/ui/PartyMemberTextStatusComponent.java`,
`friend/ui/UsernameEditorPanel.java`, `manager/client/OnlineManager.java`,
`mapping/EventInjectionSpec.java`, `runtime/ClassBytecodeCache.java`.

---

## 5. Layer 3 — decompiler/compiler artifacts (do NOT rename)

These look like obfuscation but are not; leave them alone:

- `XxxSwitchMap` classes (18 files): javac's synthetic `$SwitchMap$...`
  classes used to implement `switch` on `enum`. CFR just renamed them. The
  `T[]` array maps `enum.ordinal() → 1..N` (`value/ValueDisplayNameModeSwitchMap.java`).
- `lambda$method$N(...)`: javac-generated private methods for lambdas
  (`Vape.java:280` `lambda$registerListeners$0`).
- `Class J(String, boolean)` / fields `Class j; Class J;` in
  `mapping/MappedClasses.java:214,1424`: this is a class-name-mangle of the
  *mapping layer's own accessor names* — the recovery replaced the sample's
  name hashes with `J`, but these are static helper accessors, not user state.
- `ConstructorMarker` classes (`CPacketUseEntityActionConstructorMarker`,
  `ItemMatchRuleConstructorMarker`): CFR needs to resynthesize constructors
  whose argument order the obfuscator shuffled; markers indicate the
  synthetic ctor used for recovery.
- Single `string`/`string2`/`bl`/`n`/`n2` locals: CFR's default local names —
  harmless, cosmetic.

---

## 6. Candidate renames

### Table 1 — `ui/theme/ThemeColors.java` (single-letter color fields)

De-obfuscatable from construction args:

| Field | RGB | Candidate name | Why |
| --- | --- | --- | --- |
| `O` | 6,161,126 | `accent` | Vape-brand teal, primary interactive |
| `B` | 5,134,105 | `accentDark` | darker variant of `O` |
| `d` | 250,50,56 | `danger` | red; used for LEAVE/ADD/destructive buttons |
| `c` | 255,89,94 | `dangerLight` | lighter red |
| `T` | 47,122,229 | `infoBlue` | blue action |
| `X` | 80,141,229 | `infoBlueLight` | lighter variant |
| `I` | 236,129,44 | `warningOrange` | orange |
| `N` | 236,129,44,51 | `warningOrangeAlpha` | translucent variant |
| `Y` | 255,160,84 | `warningOrangeLight` | |
| `A` | 209,209,209 | `textPrimary` | near-white primary text |
| `f` | 209,209,209 | `textPrimaryAlt` | dup of `A` |
| `Z` | 163,163,163 | `textSecondary` | secondary gray |
| `V` | 173,173,173 | `textMidGray` | |
| `W` | 122,122,122 | `textDim` | dim gray |
| `K` | 54,53,54 | `surface` | dark panel |
| `H`,`S` | 37,36,38 | `surfaceHeader` | |
| `m` | 31,30,31 | `surfaceInset` | |
| `F` | 46,45,47 | `surfaceBorder` | |
| `R`,`a`,`o`,`y` | 35..54 | `surface*` | dark variants |
| `r` | 20,20,20 | `bgDark` | darkest background |
| `i` | 26,25,26 | `bg` | |
| `s`,`M`,`E`,`z`,`k` | white + alpha | `overlay*White*` | translucent whites |
| `u` | 0,0,0,152 | `scrim` | dim overlay |
| `h` | 89,88,89 | `divider` | |
| `C` | 115,113,115 | `disabledGray` | |
| `q` | 236,170,118 | `tanAccent` | |
| `t` | 0,0,0,0 | `transparent` | |
| `G`,`x` | computed | `accentTextContrast*` | set in `B()` |
| `j` | int | `compiledWith` / opaque | only ever 0/15; likely opaque counter |
| `J` | `ThemeColors` | `INSTANCE` | singleton |

### Table 2 — `GuiComponentContract.java`

| Token | Candidate | Note |
| --- | --- | --- |
| `t=110.0` | `defaultWidth` | default dims used across frames |
| `p=20.0` | `defaultHeight` | |
| `J` | `theme` | inherited by every component = the palette |
| `K(double)`/`S(double)`/`Y(double)`/`o(double)` | setters `setX/setY/setW/setH` | order must be confirmed per caller |
| `G$src$D$1b2f02a()` | `getX()` | double getter, mid-panel x |
| `n()` | `getY()` | |
| `L()` | `getWidth()` | frame-width semantics in usage |
| `A()` | `getHeight()` / alt layout getter | check call sites |
| `V$src$Z$1xhop3l()` | `isVisible()` | boolean getter |
| `x()`, `C()` | `defaultX/defaultLayout()` | default 0.0 hooks |
| `F()`,`H()`,`I()`,`u()` | lifecycle hooks | no-op defaults |

### Table 3 — opaque predicates (recipe of §3), per file

No rename table — these are structural deletions, not renames. Apply the
"keep the `==0` arm, delete the other, strip bookkeeping" recipe and re-run
`.\gradlew.bat check` (`verifyRecoveredSources` forbids only CFR markers, so
opaque-predicate removal does not trip verification).

---

## 7. Recommended workflow

1. **Do the junk pass first** (§4): delete `obfuscationComponents` machinery —
   mechanical, zero semantic risk.
2. **Then opaque predicates** (§3), one file at a time, diffing the two arms.
3. **Then constants/frames**: rename `ThemeColors` (Table 1) and run a global
   find/replace for `J.A` etc. through `gg/vape/ui` — high value, low risk
   because RGB values pin the semantics.
4. **Then the UI contract** (Table 2) — read call sites before renaming, since
   `A/L/d/u` are overloaded per class.
5. **Leave §5 artifacts alone.**

After each stage run:

```powershell
.\gradlew.bat verifyRecoveredSources verifyRecoveredSourceQuality
```

---

## 8. Limits

- There is no global mapping; same letters mean different things in different
  classes. Mechanical global renames will corrupt behavior.
- The two arms of an opaque branch are near-duplicates, not guaranteed
  identical — keep a copy of the file before editing.
- This tree is a recovery workspace (CC0 for the reconstruction only). Renames
  improve readability; they cannot restore the original vendor names where the
  sample hashed them away irreversibly (the `$src$` hex tails).