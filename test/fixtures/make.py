"""Makes the PDFs the PDF tool tests read. Needs reportlab, pypdf, qpdf and Pillow:
python3 make.py  (run in this folder)"""
import io, re, subprocess
from reportlab.lib.pagesizes import A4, A5, landscape
from reportlab.pdfgen import canvas
from PIL import Image
from pypdf import PdfReader, PdfWriter

# A photo-like picture: smooth gradients JPEG-compress the way photos do.
img = Image.new("RGB", (1800, 1200))
px = img.load()
for y in range(1200):
    for x in range(1800):
        px[x, y] = (x * 255 // 1800, y * 255 // 1200, (x + y) * 255 // 3000)
img.save("photo.jpg", quality=90)

c = canvas.Canvas("plain.pdf", pagesize=A4)
c.setTitle("Fixture")
c.setFont("Helvetica", 24); c.drawString(72, 760, "Page one portrait"); c.showPage()
c.setPageSize(landscape(A4)); c.setFont("Helvetica", 24); c.drawString(72, 520, "Page two landscape")
c.drawImage("photo.jpg", 72, 72, width=480, height=320); c.showPage()
c.setPageSize(A5); c.setFont("Helvetica", 24); c.drawString(40, 540, "Page three small"); c.showPage()
c.save()

# Cross-reference stream and object streams, as most newer PDFs have.
subprocess.run(["qpdf", "--object-streams=generate", "plain.pdf", "objstm.pdf"], check=True)
# Password-protected (no password to open, but encrypted).
subprocess.run(["qpdf", "--encrypt", "", "owner", "256", "--", "plain.pdf", "protected.pdf"], check=True)

# An incremental update that adds a fourth page and changes nothing else.
w = PdfWriter("plain.pdf", incremental=True)
w.add_blank_page(300, 300)
with open("incremental.pdf", "wb") as f:
    w.write(f)

# Pages that take their size, turn and resources from the page tree above them.
def obj(n, body):
    return f"{n} 0 obj\n{body}\nendobj\n"
content = b"BT /F1 20 Tf 50 300 Td (Inherited page) Tj ET"
objs = [
    obj(1, "<< /Type /Catalog /Pages 2 0 R >>"),
    obj(2, "<< /Type /Pages /Kids [3 0 R] /Count 2 /MediaBox [0 0 400 600] /Rotate 90 /Resources << /Font << /F1 4 0 R >> >> >>"),
    obj(3, "<< /Type /Pages /Parent 2 0 R /Kids [5 0 R 6 0 R] /Count 2 >>"),
    obj(4, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"),
    obj(5, "<< /Type /Page /Parent 3 0 R /Contents 7 0 R >>"),
    obj(6, "<< /Type /Page /Parent 3 0 R /Contents 7 0 R /Rotate 0 >>"),
    f"7 0 obj\n<< /Length {len(content)} >>\nstream\n" + content.decode() + "\nendstream\nendobj\n",
]
out = "%PDF-1.4\n"
offsets = []
for o in objs:
    offsets.append(len(out)); out += o
x = len(out)
out += f"xref\n0 {len(objs)+1}\n0000000000 65535 f \n" + "".join(f"{o:010d} 00000 n \n" for o in offsets)
out += f"trailer\n<< /Size {len(objs)+1} /Root 1 0 R >>\nstartxref\n{x}\n%%EOF\n"
open("inherited.pdf", "w", encoding="latin-1").write(out)

# Damaged: the cross-reference offsets all point to the wrong place.
damaged = open("plain.pdf", "rb").read()
damaged = re.sub(rb"startxref\s+\d+", b"startxref\n999999", damaged)
open("damaged.pdf", "wb").write(damaged)
