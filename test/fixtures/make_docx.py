"""Makes report.docx, a Word file written by another program (python-docx), for the Write PDF
export tests: headings, lists, a table, a picture, a page break and a header with a page number,
which Write doesn't show. Needs python-docx and Pillow: python3 make_docx.py"""
import io
from docx import Document
from docx.shared import Inches, Pt
from docx.enum.text import WD_BREAK
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from PIL import Image, ImageDraw

doc = Document()
s = doc.sections[0]
s.page_width, s.page_height = Inches(8.5), Inches(11)
for side in ("left_margin", "right_margin", "top_margin", "bottom_margin"):
    setattr(s, side, Inches(1))

# Header with a PAGE field.
hp = s.header.paragraphs[0]
hp.text = "Field notes - page "
run = hp.add_run()
for kind, text in (("begin", None), (None, " PAGE "), ("end", None)):
    if kind:
        el = OxmlElement("w:fldChar"); el.set(qn("w:fldCharType"), kind)
    else:
        el = OxmlElement("w:instrText"); el.text = text
    run._r.append(el)

doc.add_heading("Voyager field report", 0)
doc.add_heading("Summary", 1)
words = ("The probe crossed the outer belt and sent back clear pictures of the bands, "
         "the storms and the moons, while the team checked every reading twice. ")
for i in range(14):
    doc.add_paragraph("Paragraph %d. " % (i + 1) + words * 3)
doc.add_heading("Checklist", 2)
for t in ("Antenna pointed home", "Cameras warmed up", "Tape recorder rewound"):
    doc.add_paragraph(t, style="List Bullet")
for t in ("Download frames", "Check colour", "Publish"):
    doc.add_paragraph(t, style="List Number")
p = doc.add_paragraph("Before the break.")
p.add_run().add_break(WD_BREAK.PAGE)
doc.add_paragraph("After the break, on a new page.")
table = doc.add_table(rows=3, cols=3)
for r in range(3):
    for c in range(3):
        table.cell(r, c).text = "R%dC%d" % (r + 1, c + 1)
img = Image.new("RGB", (800, 400), (227, 168, 87))
d = ImageDraw.Draw(img)
for y in range(0, 400, 40):
    d.rectangle([0, y, 800, y + 18], fill=(142, 91, 60))
d.ellipse([480, 200, 640, 270], fill=(208, 96, 63))
buf = io.BytesIO(); img.save(buf, "PNG"); buf.seek(0)
doc.add_picture(buf, width=Inches(4))
for i in range(10):
    doc.add_paragraph("Closing %d. " % (i + 1) + words * 2)
doc.save("report.docx")
