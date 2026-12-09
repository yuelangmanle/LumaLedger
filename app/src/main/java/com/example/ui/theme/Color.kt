package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Light Quiet-Luxury Glacier Pearl & Sunlit Porcelain Glass Palette
val LumaLightBackground = Color(0xFFE9EEF5)        // Luminous cool-pearl mist canvas (gives glass real light to refract)
val LumaLightSurface = Color(0xFFE0E6EF)           // Recessed atmospheric glass stone
val LumaLightGlassCard = Color(0xB8FFFFFF)         // Translucent frosted crystal white (~72% alpha)
val LumaLightGlassStrong = Color(0xDCFFFFFF)       // Elevated frosted crystal dock (~86% alpha)
val LumaLightBorderSpecular = Color(0xFFFFFFFF)    // Pure Fresnel catchlight rim
val LumaLightHairline = Color(0x1E141B29)          // Precision stone hairline
val LumaLightTextPrimary = Color(0xFF11141B)       // Deep obsidian editorial ink
val LumaLightTextSecondary = Color(0xFF525A69)     // Cool architectural graphite
val LumaLightTextTertiary = Color(0xFF838C9B)      // Muted slate mist

// Dark Brushed Midnight Sapphire & Smoked Obsidian Glass Palette
val LumaDarkBackground = Color(0xFF080B12)         // Deep midnight sapphire-obsidian canvas
val LumaDarkSurface = Color(0xFF121722)            // Recessed midnight titanium slate
val LumaDarkGlassCard = Color(0x9E171D2B)          // Translucent smoked obsidian crystal (~62% alpha)
val LumaDarkGlassStrong = Color(0xD8192030)        // Elevated frosted midnight dock
val LumaDarkBorderSpecular = Color(0x38FFFFFF)     // Luminous sapphire-glass top edge
val LumaDarkHairline = Color(0x22FFFFFF)           // Precision dark hairline
val LumaDarkTextPrimary = Color(0xFFF5F6FA)        // Pure warm alabaster ink
val LumaDarkTextSecondary = Color(0xFFA0A8B8)      // Brushed titanium pewter
val LumaDarkTextTertiary = Color(0xFF6B7486)       // Muted midnight basalt

// Quiet-Luxury Editorial Accents (Zero Neon / Zero AI Slop)
val LumaObsidianInk = Color(0xFF1D2228)            // Signature light-mode primary ink
val LumaSteelAccent = Color(0xFF4B6988)            // Brushed slate blue (dark-mode safe with white)
val LumaChampagneGold = Color(0xFF9A7B4F)          // Burnished champagne gold (light)
val LumaChampagneBright = Color(0xFFCBB082)        // Illuminated champagne gold (dark)
val LumaSlate = Color(0xFF495666)                  // Architectural slate
val LumaMineralTeal = Color(0xFF3A6B6E)            // Mineral teal
val LumaHeritageSage = Color(0xFF287050)           // Muted heritage pine (income)
val LumaHeritageSageBright = Color(0xFF4BA87D)     // Dark-mode sage
val LumaTerracotta = Color(0xFFB84437)             // Terracotta vermilion (expense/alert)
val LumaTerracottaBright = Color(0xFFE06D5E)       // Dark-mode terracotta
val LumaWarmOchre = Color(0xFFB37A22)              // Warm ochre (amber warning)
val LumaWarmOchreBright = Color(0xFFDAA44A)        // Dark-mode ochre

// Backward-compatible aliases mapped to refined tones
val LumaSapphire = LumaObsidianInk
val LumaIndigo = LumaSlate
val LumaCyan = LumaMineralTeal
val LumaViolet = LumaChampagneGold
val LumaEmerald = LumaHeritageSage
val LumaCoral = LumaTerracotta
val LumaAmber = LumaWarmOchre
val LumaPink = Color(0xFFA64B5E)
val LumaTeal = LumaMineralTeal
