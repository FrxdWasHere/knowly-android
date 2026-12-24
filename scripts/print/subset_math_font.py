#!/usr/bin/env python3
"""Regenerate the bundled math-font subset for vector PDF.

Source: Noto Sans Math Regular 2.001 (SIL OFL 1.1), e.g. Debian
fonts-noto-core /usr/share/fonts/truetype/noto/NotoSansMath-Regular.ttf.
The subset covers exactly MATH_FONT_CHARS in EmbeddedMathFont.kt
(Greek + math operators/symbols); PrintMathFontTest asserts the
bundled cmap equals that set, so change both together.

Usage: subset_math_font.py [source.ttf] [output.ttf]
Requires fontTools.
"""
import sys
from fontTools import subset
from fontTools.ttLib import TTFont

CHARSET = (
    "ΑΒΓΔΕΖΗΘΙΚΛΜΝΞΟΠΡΣΤΥΦΧΨΩαβγδεζηθικλμνξοπρςστυφχψ"
    "ωϑϕϖ≤≥≠≈≡≢≪≫∞√∑∏∫∮∂∇∈∉∋⊂⊃⊆⊇∪∩∅∀∃¬∧∨⊕⊗⊙⊥∥∠∝∴∵∼≃≅→"
    "←↔⇒⇐⇔↦⟶⟵′″⋯⋮⋱△▽−∓∔∕∖∗∘∙∶∷∸∺∻∽∾∿≀≁≂≄≆≇≊≋≌≍≎≏≐≑≒≓≔"
    "≕≖≗≘≙≚≛≜≝≞≟≣≦≧≨≩≬≭≮≯≰≱≲≳≴≵≶≷≸≹≺≻≼≽≾≿⊀⊁⊄⊅⊈⊉⊊⊋⊌⊍⊎⊏"
    "⊐⊑⊒⊓⊔⊖⊘⊚⊛⊜⊝⊞⊟⊠⊡⊢⊣⊤⊦⊧⊨⊩⊪⊫⊬⊭⊮⊯⊰⊱⊲⊳⊴⊵⊶⊷⊸⊹⊺⊻⊼⊽⊾⊿⋀⋁⋂⋃"
    "⋄⋅⋆⋇⋈⋉⋊⋋⋌⋍⋎⋏⋐⋑⋒⋓⋔⋕⋖⋗⋘⋙⋚⋛⋜⋝⋞⋟⋠⋡⋢⋣⋤⋥⋦⋧⋨⋩⋪⋫⋬⋭⋰⋲⋳⋴⋵⋶"
    "⋷⋸⋹⋺⋻⋼⋽⋾⋿"
)

def main() -> None:
    source = sys.argv[1] if len(sys.argv) > 1 else (
        "/usr/share/fonts/truetype/noto/NotoSansMath-Regular.ttf")
    output = sys.argv[2] if len(sys.argv) > 2 else (
        "feature/print/src/main/resources/fonts/"
        "noto_sans_math_subset.ttf")
    font = TTFont(source)
    cmap = font.getBestCmap()
    missing = [c for c in CHARSET if ord(c) not in cmap]
    if missing:
        raise SystemExit(f"source lacks glyphs: {''.join(missing)}")
    options = subset.Options(
        layout_features=[],
        name_IDs=[0, 1, 2, 3, 4, 6, 13, 14],
        notdef_outline=True,
        recalc_bounds=True,
        hinting=False,
        drop_tables=["GSUB", "GPOS", "GDEF", "MATH", "DSIG"],
    )
    subsetter = subset.Subsetter(options)
    subsetter.populate(text=CHARSET)
    subsetter.subset(font)
    font.save(output)
    print(f"wrote {output} ({len(CHARSET)} glyphs)")

if __name__ == "__main__":
    main()
