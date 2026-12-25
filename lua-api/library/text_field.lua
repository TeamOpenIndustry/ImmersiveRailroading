---@meta

--- ImmersiveRailroading Lua API for text fields.
---
--- Create an instance with `text_field.new("name")`.

---@alias text_field.Align "left"|"center"|"right" # Case-insensitive when set; `getState` returns it in upper case.
---@alias text_field.VerticalAlign "top"|"middle"|"bottom" # Case-insensitive when set; `getState` returns it in upper case.

---@class text_field.Definition
---@field object string Name of the model object the text is rendered on.
---@field resX number Horizontal resolution of the text surface in pixels.
---@field resY number Vertical resolution of the text surface in pixels.
---@field linked any Linked text field(s) from the stock's configuration (Java object).
---@field fullbright boolean Whether the text ignores world lighting.
---@field global boolean Whether `update` applies to every stock in the consist.
---@field selectable boolean Whether the field can be selected by players.
---@field availableFonts string[] Identifiers of the fonts this field may use.

---@class text_field.State
---@field color string Text color.
---@field text string Displayed text.
---@field align string Horizontal alignment, in upper case.
---@field verticalAlign string Vertical alignment, in upper case.
---@field font string Identifier of the font.
---@field gap number Gap between lines of text.
---@field offset number Offset of the text.
---@field scale number Text scale.

--- Constructor of the text field class.
---@class text_field
---@field TYPE string Type name of this class.
text_field = {}

--- Creates a handle to the text field with the given name.
---@param name string Name of a text field defined on this stock.
---@return text_field.Instance
function text_field.new(name) end

--- Handle to one named text field on the stock the script is attached to.
---
--- Setters only change the local state of this handle and return the handle
--- itself, so they can be chained. Call `update` to apply the state to the
--- stock and send it to all clients.
---@class text_field.Instance
---@field name string Name of the Text Field
local TextFieldInstance = {}

--- Sets the text color.
---@param color string
---@return text_field.Instance self
function TextFieldInstance:setColor(color) end

--- Sets the displayed text.
---@param text string
---@return text_field.Instance self
function TextFieldInstance:setText(text) end

--- Sets the horizontal alignment. Raises an error for an unknown value.
---@param align text_field.Align
---@return text_field.Instance self
function TextFieldInstance:setAlign(align) end

--- Sets the vertical alignment. Raises an error for an unknown value.
---@param verticalAlign text_field.VerticalAlign
---@return text_field.Instance self
function TextFieldInstance:setVerticalAlign(verticalAlign) end

--- Sets the font.
---@param font string Font identifier (`modid:path`); see `font.getLoadedFonts` and `text_field.Definition.availableFonts`.
---@return text_field.Instance self
function TextFieldInstance:setFont(font) end

--- Sets the gap between lines of text.
---@param gap number
---@return text_field.Instance self
function TextFieldInstance:setGap(gap) end

--- Sets the offset of the text.
---@param offset number
---@return text_field.Instance self
function TextFieldInstance:setOffset(offset) end

--- Sets the text scale.
---@param scale number
---@return text_field.Instance self
function TextFieldInstance:setScale(scale) end

--- Applies the current state to the stock and sends it to all clients.
--- If the field is `global`, it is applied to every stock in the consist.
---@return nil
function TextFieldInstance:update() end

--- Returns the definition of this text field from the stock's configuration.
--- The returned table is a snapshot; changing it has no effect.
---@return text_field.Definition
function TextFieldInstance:getDefinition() end

--- Returns the current state of this handle.
--- The returned table is a snapshot; use the setters and `update` to change it.
---@return text_field.State
function TextFieldInstance:getState() end