# Sources for the README pictures

The pictures in `docs/images/` are drawings of the app's own screens, made from the sizes, words and
glyphs in the Android code. They are not photos of a phone: `settings*.png`, `checklist-*.png`
and `glyphs.png`. (`claude-code`, `text-small`, `text-large`, `phone-use` and `phone-use-open` are
real screenshots, and `icon.png` is the app icon: none of them is made here.) To redraw the drawings
(after a change to the app's name or wording), edit the text in these files to match the app, then run, with Node.js and
Playwright installed:

    node render.js ../

Then reduce each picture to 64 colours, as the committed ones are, to keep it small:

    python3 -c "import glob; from PIL import Image as I; [I.open(f).convert('RGB').quantize(64, method=I.Quantize.MEDIANCUT, dither=I.Dither.NONE).save(f, optimize=True) for f in glob.glob('../settings*.png') + glob.glob('../checklist-*.png') + ['../glyphs.png']]"
