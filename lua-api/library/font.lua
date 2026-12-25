---@meta

--- ImmersiveRailroading Lua API for fonts.
---
--- Create an instance with `font.new("modid:path/to/font")`.

--- Constructor and static functions of the font class.
---@class font
---@field TYPE string Type name of this class.
font = {}

--- Creates a font object for the given identifier.
--- Unknown identifiers fall back to the default font.
---@param identifier string Font identifier (`modid:path`); see `font.getLoadedFonts`.
---@return font.Instance
function font.new(identifier) end

--- Returns the identifiers of all fonts that are currently loaded.
---@return string[]
function font.getLoadedFonts() end

--- A font object created with `font.new`. Wraps one font and reports its character metrics.
---@class font.Instance
---@field key string Identifier the font was created with. Kept even when the font was not found and the default font is used instead.
local FontInstance = {}

--- Returns the width of a character in pixels.
---@param character string Character.
---@return number width
function FontInstance:getCharWidthPx(character) end

--- Returns the height of a character in pixels.
---@param character string Character.
---@return number height
function FontInstance:getCharHeightPx(character) end