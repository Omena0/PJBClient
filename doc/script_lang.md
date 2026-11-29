# PBScript Language Specification (v0.1)

## 1. Overview

PBScript is a restricted, event-driven scripting language designed for safe client-side execution.
It features:

* Python-like syntax (indentation-based)
* Structs (no classes)
* First-class functions
* Event system via decorators
* Capability-based security
* Controlled imports via server
* Method-call fallback (`a.b(...) → b(a, ...)`)

---

## 2. Lexical Structure

### Tokens

```py
IDENTIFIER  = letter (letter | digit | "_")*
NUMBER      = digit+ ("." digit+)?
STRING      = '"' ... '"'
BOOLEAN     = "true" | "false"
NULL        = "null"
```

### Indentation

* Uses Python-style INDENT / DEDENT tokens
* Blocks are defined by indentation

---

## 3. Program

```py
program = { statement }
```

---

## 4. Statements

### 4.1 Simple Statements

```py
assignment
expr_stmt
return_stmt
throw_stmt
import_stmt
capability_stmt
```

### 4.2 Compound Statements

```py
if_stmt
while_stmt
for_stmt
func_def
struct_def
try_stmt
decorated_stmt
```

---

## 5. Capability System

```py
capability(["cap1", "cap2", ...])
```

* Must appear at top-level
* Declares required permissions
* All external API calls are validated against capabilities
* Member access is gated by capability names: read/method uses `Class.member`, write uses `Class._rw.member`

---

## 6. Imports

```py
import("path") as name
```

* Loads script from server
* Cached after first load
* Returns module object

---

## 7. Structs

### Definition

```py
struct Vec2:
    x
    y = 0
```

### Rules

* No methods
* No inheritance
* Fixed fields

---

## 8. Functions

```py
def name(param: type = default, ...) -> type:
    ...
```

* First-class values
* Support recursion
* Optional type annotations

---

## 9. Decorators

```py
@decorator(args)
def foo():
    ...
```

or

```py
@event("frame"):
    ...
```

* Applied at definition time
* User-defined decorators allowed

---

## 10. Events

```py
@event("frame"):
    ...

@event("key", key="K"):
    ...
```

* Register handlers for runtime events
* Top-level code runs at initialization

---

## 11. Control Flow

### If

```py
if condition:
    ...
else:
    ...
```

### While

```py
while condition:
    ...
```

### For

```py
for x in iterable:
    ...
```

---

## 12. Exceptions

```py
try:
    ...
except e:
    ...
```

```py
throw("error message")
```

* Errors are strings only
* No exception types or tracebacks

---

## 13. Expressions

### Types

```py
number
string
boolean
null
list
dict
identifier
```

### Lists / Dicts

```py
[1, 2, 3]
{ key: value }
```

### Attribute Access

```py
a.b
```

Attribute reads require an explicit capability when the object is a
runtime-exposed proxy.

### Function Calls

```py
f(x, y)
```

### Operators

```py
+  -  *  /  %
== != < > <= >=
and or not
```

---

## 14. Assignment

```py
x = expr
```

Attribute assignment is supported on objects:

```py
obj.field = expr
```

---

## 15. Return / Throw

```py
return expr
throw("error")
```

---

## 16. Type Annotations

```py
int
string
list[int]
Vec2
```

* Optional
* Not strictly enforced initially

---

## 17. f-Strings

```py
f"Value: {x}"
```

---

## 18. Special Semantics

### Method Call Fallback

For:

```py
a.b(x, y)
```

Resolution:

1. If `a` has property `b`:
   → call `a.b(x, y)`

2. Else if global function `b` exists:
   → call `b(a, x, y)`

3. Else:
   → error

Rules:

* Applies ONLY to function calls
* Does NOT apply to property access or assignment

---

## 19. Built-in Functions

```py
print()
range()
len()
request()
import()
keybind_register()
keybind_unregister()
raycast()
entities_list()
entities_query()
spawn_particle()
metrics()
hud_text()
hud_update()
hud_remove()
```

---

## 20. Runtime Model

1. Script is loaded
2. Top-level code executes
3. Events are registered
4. Runtime loop triggers events

---

## 21. Safety Model

* Capability-based API access
* No filesystem access
* No networking except `request()`
* Execution limits enforced externally:

  * CPU time
  * memory usage
  * recursion depth

---

## 22. Memory Model

* Reference counting GC
* Cycles may require future handling

---

## 23. Example

```py
capability([
    "event.frame",
    "draw.2d.component.text"
])

frame = 0

text = draw_2d.component.text(
    text="Frame: 0",
    font_size=45,
    pos=[0, 0]
)

@event("frame"):
    frame += 1
    text.update(
        text=f"Frame: {frame}"
    )
```
