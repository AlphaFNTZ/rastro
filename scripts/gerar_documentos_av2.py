#!/usr/bin/env python3
"""Gera o relatório (PDF e DOCX) e os slides (PPTX e PDF) da AV2 a partir das fontes do repositório.

Entradas:
  docs/relatorio/RELATORIO_AV2.md   texto do relatório, com marcadores
                                     <!-- incluir: caminho [| primeiro | demais | resumo] -->  (aceita * no nome)
                                     <!-- figura: caminho | legenda -->
  docs/evidencias/resultados/av2/*.md|.svg   gerados por EvidenciasAv2Test (scripts/av2_evidencias.ps1)
Saídas:
  docs/relatorio/RELATORIO_AV2.pdf e .docx
  docs/presentations/apresentacao_final_AV2.pptx e .pdf

Requer: pandoc, python-playwright (Chromium ou Google Chrome), python-pptx, matplotlib, rsvg-convert e LibreOffice
(soffice). Reaproveita a identidade visual da AV1 (scripts/gerar_documentos_av1.py: CSS, fonte, cores e ícones).
Nenhum número medido é digitado aqui: os dos slides são lidos das tabelas de resultados/av2; o que ainda não existe
aparece como pendência.

Uso: python scripts/gerar_documentos_av2.py [relatorio | slides]
"""

import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import gerar_documentos_av1 as av1  # noqa: E402  (só constantes e o CSS; o módulo não executa nada ao ser importado)

RAIZ, DOCS, EVID, REL, APRES, FONTE = av1.RAIZ, av1.DOCS, av1.EVID, av1.REL, av1.APRES, av1.FONTE
RES2 = EVID / "resultados" / "av2"

# Quem apresenta cada bloco (aparece na capa) e cada slide (rodapé). Preencher quando o grupo decidir.
APRESENTADORES = {"Fundamentação": "João Paulo", "MVP ao vivo": "Juliano", "Resultados": "Andre"}
APRESENTADOR_SLIDE = {}
DATA_APRESENTACAO = "07/12/2026"
# Nome de cada aparelho (pasta em dados/av2) e de cada nó da malha visto nos relogio_ (o LG trocou de identidade ao ser reinstalado em 04/12).
# O SM-A256E e o nó f2aa3f2c são os dois receptores do SOS de 06/12, aparelhos de fora do grupo (sem nome de pessoa).
APARELHOS = {"andre": "Andre", "juliano": "Juliano", "juliano-lm-x120": "LG", "samsung-sm-a256e": "SM-A256E"}
NOS = {"b4c27c32": "Juliano", "5090eeef": "Andre", "11879377": "LG", "f2aa3f2c": "2º receptor"}


def pendente(texto):
    return f"⟪Pendente: {texto}⟫"


# --------------------------------------------------------------------------------------------- relatório
def _preparar_incluido(alvo: Path, modo: str) -> str:
    linhas = alvo.read_text(encoding="utf-8").splitlines()
    if linhas and linhas[0].startswith("# "):
        linhas = linhas[1:]
    saida, codigo = [], False
    for l in linhas:
        if l.startswith("```"):
            codigo = not codigo
        if not codigo and l.startswith("#"):
            l = "###" + l.lstrip("#")  # rebaixa os títulos internos
        saida.append(l)
    texto = "\n".join(saida).strip()
    # Figuras do arquivo incluído: caminho relativo à pasta dele.
    texto = re.sub(r"!\[([^\]]*)\]\((?!/|https?:)([^)\s]+)\)",
                   lambda m: f"![{m.group(1)}]({(alvo.parent / m.group(2)).resolve().as_posix()})", texto)
    if alvo.name == "testes_unidade.md":
        texto = re.sub(r"```text.*?```", "_Saída completa do Gradle em `docs/evidencias/resultados/av2/testes_unidade.md`._",
                       texto, flags=re.S)
        if modo == "resumo":
            linhas = re.findall(r"^\|\s*(com\.[^|]+)\|\s*(\d+)\s*\|\s*(\d+)\s*\|\s*(\d+)\s*\|\s*(\d+)\s*\|", texto, flags=re.M)
            tot = [sum(int(l[i]) for l in linhas) for i in range(1, 5)]
            cab = [l for l in texto.splitlines() if l.startswith("- ")]
            texto = "\n".join(cab) + (f"\n\n**Total: {tot[0]} testes em {len(linhas)} classes, {tot[1]} falhas, {tot[2]} erros, "
                                      f"{tot[3]} ignorados.** A tabela por classe está no Apêndice A.4.")
    return texto


def resolver_inclusoes(md: str) -> str:
    def incluir(m):
        partes = [p.strip() for p in m.group(1).split("|")]
        rel, modo = partes[0], (partes[1] if len(partes) > 1 else "")
        alvos = sorted(EVID.glob(rel)) if "*" in rel else ([EVID / rel] if (EVID / rel).exists() else [])
        alvos = [a for a in alvos if a.is_file()]
        if modo == "primeiro":
            alvos = alvos[:1]
        elif modo == "demais":
            if not alvos:
                return pendente(f"`{rel}` (gerado por `scripts\\av2_evidencias.ps1` depois da coleta)")
            alvos = alvos[1:]
            if not alvos:
                return "_Só um aparelho tem este registro; a tabela dele está no corpo do relatório._"
        if not alvos:
            return pendente(f"`{rel}` (gerado por `scripts\\av2_evidencias.ps1` depois da coleta: docs/evidencias/dados/av2/LEIAME.md)")
        return "\n\n".join(_preparar_incluido(a, modo) for a in alvos)

    def figura(m):
        rel, legenda = [p.strip() for p in m.group(1).split("|", 1)]
        alvo = EVID / rel
        if not alvo.exists():
            alvo = next((alvo.with_suffix(e) for e in (".png", ".jpg", ".jpeg", ".svg") if alvo.with_suffix(e).exists()), alvo)
        if not alvo.exists():
            return pendente(f"captura `docs/evidencias/{rel}`")
        return f"![{legenda}]({alvo.as_posix()})"

    md = re.sub(r"<!--\s*incluir:\s*(.+?)\s*-->", incluir, md)
    md = re.sub(r"<!--\s*figura:\s*(.+?)\s*-->", figura, md)
    return md


CSS_EXTRA = """
math[display="block"] { margin: 5pt 0 8pt 0; font-size: 12pt; }
math { font-size: 10.5pt; }
figure img[src$=".svg"] { max-width: 88%; }
"""


def _abrir_navegador(p):
    try:
        return p.chromium.launch()
    except Exception:
        for caminho in ("/usr/bin/google-chrome", "/usr/bin/chromium", "/usr/bin/chromium-browser"):
            if Path(caminho).exists():
                return p.chromium.launch(executable_path=caminho)
        return p.chromium.launch(channel="chrome")


def paginas_do_corpo(pdf: Path):
    """Páginas antes do Apêndice A (o limite de 15 páginas do roteiro não conta apêndices)."""
    try:
        from pypdf import PdfReader
    except ImportError:
        return None, None
    r = PdfReader(str(pdf))
    for i, pg in enumerate(r.pages):
        if any(l.strip().startswith("Apêndice A —") for l in (pg.extract_text() or "").splitlines()):
            return i, len(r.pages)
    return len(r.pages), len(r.pages)


def gerar_relatorio():
    md = resolver_inclusoes((REL / "RELATORIO_AV2.md").read_text(encoding="utf-8"))
    md = re.sub(r"<!--.*?-->", "", md, flags=re.S)
    entrada = "markdown+pipe_tables+fenced_divs+tex_math_dollars+implicit_figures"
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        (tmp / "rel.md").write_text(md, encoding="utf-8")
        (tmp / "estilo.css").write_text(av1.CSS.replace("FONTE", FONTE.as_uri()) + CSS_EXTRA, encoding="utf-8")
        html = tmp / "rel.html"
        subprocess.run(["pandoc", str(tmp / "rel.md"), "-f", entrada, "-t", "html5", "-s", "--mathml",
                        "--css", str(tmp / "estilo.css"), "--embed-resources", "--metadata", "lang=pt-BR",
                        "-o", str(html)], check=True)
        texto = html.read_text(encoding="utf-8")
        texto = re.sub(r"⟪([^⟫]*)⟫", r'<span class="pendente">⟪\1⟫</span>', texto)
        html.write_text(texto, encoding="utf-8")
        from playwright.sync_api import sync_playwright
        with sync_playwright() as p:
            nav = _abrir_navegador(p)
            pg = nav.new_page()
            pg.goto(html.as_uri())
            pg.pdf(path=str(REL / "RELATORIO_AV2.pdf"), format="A4", print_background=True,
                   display_header_footer=True, header_template="<span></span>",
                   footer_template='<div style="font-size:7pt;width:100%;text-align:center;color:#888;">'
                                   'Rastro · AV2 · <span class="pageNumber"></span>/<span class="totalPages"></span></div>',
                   margin={"top": "16mm", "bottom": "16mm", "left": "15mm", "right": "15mm"})
            nav.close()
        subprocess.run(["pandoc", str(tmp / "rel.md"), "-f", entrada, "-o", str(REL / "RELATORIO_AV2.docx"),
                        "--resource-path", str(EVID)], check=True)
    corpo, total = paginas_do_corpo(REL / "RELATORIO_AV2.pdf")
    print("relatório:", REL / "RELATORIO_AV2.pdf", f"({corpo} páginas de corpo, {total} no total)" if corpo else "")
    if corpo and corpo > 15:
        print("ATENÇÃO: o corpo passou de 15 páginas (roteiro, 10.1): corte texto ou mande tabelas para o apêndice.")


# --------------------------------------------------------------------------------------------- leitura dos resultados
def ler(nome):
    alvo = RES2 / nome
    return alvo.read_text(encoding="utf-8") if alvo.exists() else None


def ler_glob(padrao):
    return [a.read_text(encoding="utf-8") for a in sorted(RES2.glob(padrao))]


def tabelas(texto):
    """Tabelas Markdown do texto: lista de (cabeçalho, linhas), com as células já sem espaços."""
    if not texto:
        return []
    def celulas(l):
        return [c.strip() for c in re.split(r"(?<!\\)\|", l.strip().strip("|"))]
    linhas, out, i = texto.splitlines(), [], 0
    while i < len(linhas):
        if linhas[i].startswith("|") and i + 1 < len(linhas) and re.match(r"^\|[\s:|-]+\|$", linhas[i + 1].strip()):
            cab, corpo = celulas(linhas[i]), []
            i += 2
            while i < len(linhas) and linhas[i].startswith("|"):
                corpo.append(celulas(linhas[i]))
                i += 1
            out.append((cab, corpo))
        else:
            i += 1
    return out


def achar(texto, padrao, grupo=1):
    if not texto:
        return None
    m = re.search(padrao, texto)
    return m.group(grupo) if m else None


def svg_para_png(svg: Path, destino: Path):
    if svg.exists() and shutil.which("rsvg-convert"):
        subprocess.run(["rsvg-convert", "-z", "2.5", "-b", "white", str(svg), "-o", str(destino)], check=True)
        return destino
    return None


def formula_png(latex: str, destino: Path, tam=22, cor="white"):
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt
    fig = plt.figure(figsize=(0.01, 0.01))
    fig.text(0, 0, f"${latex}$", fontsize=tam, color=cor)
    fig.savefig(str(destino), dpi=220, transparent=True, bbox_inches="tight", pad_inches=0.03)
    plt.close(fig)
    from PIL import Image
    with Image.open(destino) as im:
        return im.size  # (largura, altura) em pixels a 220 dpi


# --------------------------------------------------------------------------------------------- slides
def gerar_slides():
    from lxml import etree
    from pptx import Presentation
    from pptx.dml.color import RGBColor
    from pptx.enum.shapes import MSO_CONNECTOR, MSO_SHAPE
    from pptx.enum.text import MSO_ANCHOR, PP_ALIGN
    from pptx.oxml.ns import qn
    from pptx.util import Emu, Pt

    def rgb(h):
        return RGBColor.from_string(h.lstrip("#"))

    prs = Presentation()
    prs.slide_width, prs.slide_height = Emu(12192000), Emu(6858000)  # 16:9
    vazio = prs.slide_layouts[6]
    FONTE_NOME = "Plus Jakarta Sans"
    cm = lambda v: Emu(int(v * 360000))
    ICONES = APRES / "icones"
    TOTAL = 11
    TINTA, TINTA2, CINZA, CINZA_CLARO = "0D0F14", "1C1F2B", "5F6375", "A9ADBD"
    VIOL, VIOL_CLARO, VIOL_SUAVE = av1.VIOLETA.lstrip("#"), "EEEBFC", "C9C1FF"
    VERDE_, VERDE_CLARO = av1.VERDE.lstrip("#"), "E2F5EC"
    VERM, VERM_CLARO = av1.VERMELHO.lstrip("#"), "FDECEC"
    BRANCO, AMARELO = "FFFFFF", "FFF1C2"
    COR_BLOCO = {"Fundamentação": VIOL, "MVP ao vivo": VERDE_, "Resultados": TINTA}
    tmp = Path(tempfile.mkdtemp(prefix="rastro-slides-"))

    def forma(sl, x, y, w, h, fill=None, line=None, tipo=MSO_SHAPE.ROUNDED_RECTANGLE, raio_cm=0.3):
        s = sl.shapes.add_shape(tipo, cm(x), cm(y), cm(w), cm(h))
        if tipo == MSO_SHAPE.ROUNDED_RECTANGLE:
            s.adjustments[0] = min(0.5, raio_cm / min(w, h))
        if fill:
            s.fill.solid(); s.fill.fore_color.rgb = rgb(fill)
        else:
            s.fill.background()
        if line:
            s.line.color.rgb = rgb(line); s.line.width = Pt(1)
        else:
            s.line.fill.background()
        s.shadow.inherit = False
        return s

    def texto(sl, x, y, w, h, paragrafos, tam=16, cor=TINTA, negrito=False, alinh=PP_ALIGN.LEFT,
              ancora=MSO_ANCHOR.TOP, espaco=6):
        tb = sl.shapes.add_textbox(cm(x), cm(y), cm(w), cm(h))
        tf = tb.text_frame
        tf.word_wrap = True
        tf.margin_left = tf.margin_right = tf.margin_top = tf.margin_bottom = 0
        tf.vertical_anchor = ancora
        if not isinstance(paragrafos, list):
            paragrafos = [paragrafos]
        for i, p in enumerate(paragrafos):
            par = tf.paragraphs[0] if i == 0 else tf.add_paragraph()
            par.alignment = alinh
            par.space_after = Pt(espaco)
            for parte in (p if isinstance(p, list) else [p]):
                t, o = (parte, {}) if isinstance(parte, str) else parte
                # Pendências em destaque; o resto no estilo pedido.
                for pedaco in re.split(r"(⟪[^⟫]*⟫)", t):
                    if not pedaco:
                        continue
                    r = par.add_run(); r.text = pedaco
                    r.font.size = Pt(o.get("tam", tam)); r.font.bold = o.get("negrito", negrito)
                    pend = pedaco.startswith("⟪")
                    r.font.color.rgb = rgb("B07800" if pend else o.get("cor", cor))
                    r.font.name = FONTE_NOME
        return tb

    def icone(sl, nome, x, y, d, fundo):
        forma(sl, x, y, d, d, fill=fundo, tipo=MSO_SHAPE.OVAL)
        arq = ICONES / f"{nome}.png"
        if arq.exists():
            m = d * 0.24
            sl.shapes.add_picture(str(arq), cm(x + m), cm(y + m), cm(d - 2 * m), cm(d - 2 * m))

    def seta(sl, x1, y1, x2, y2, cor=CINZA):
        c = sl.shapes.add_connector(MSO_CONNECTOR.STRAIGHT, cm(x1), cm(y1), cm(x2), cm(y2))
        c.line.color.rgb = rgb(cor); c.line.width = Pt(2.25)
        fim = etree.SubElement(c.line._get_or_add_ln(), qn("a:tailEnd"))
        fim.set("type", "triangle"); fim.set("w", "med"); fim.set("len", "med")

    def rodape(bloco, numero):
        quem = APRESENTADOR_SLIDE.get(numero) or APRESENTADORES.get(bloco, "")
        return " · ".join(x for x in (bloco, quem) if x)

    def base(titulo, bloco, numero, escuro=False):
        sl = prs.slides.add_slide(vazio)
        f = sl.background.fill; f.solid(); f.fore_color.rgb = rgb(TINTA if escuro else BRANCO)
        cor = VIOL if (escuro and bloco == "Resultados") else COR_BLOCO[bloco]
        larg = 0.95 + 0.235 * len(bloco)
        forma(sl, 1.6, 0.95, larg, 0.72, fill=cor, raio_cm=0.36)
        texto(sl, 1.6, 0.95, larg, 0.72, bloco.upper(), tam=10.5, cor=BRANCO, negrito=True, alinh=PP_ALIGN.CENTER,
              ancora=MSO_ANCHOR.MIDDLE, espaco=0)
        texto(sl, 1.6, 1.9, 30.6, 1.5, titulo, tam=28, cor=BRANCO if escuro else TINTA, negrito=True, espaco=0)
        cr = CINZA_CLARO if escuro else CINZA
        texto(sl, 1.6, 17.95, 24, 0.6, f"Rastro · Apresentação Final · {rodape(bloco, numero)}", tam=10, cor=cr, espaco=0)
        texto(sl, 28.2, 17.95, 4.07, 0.6, f"{numero}/{TOTAL}", tam=10, cor=cr, alinh=PP_ALIGN.RIGHT, espaco=0)
        return sl

    def imagem_formula(sl, latex, x, y, altura_cm, cor="white", nome=None, largura_max=None):
        destino = tmp / f"f_{nome or abs(hash(latex))}.png"
        larg_px, alt_px = formula_png(latex, destino, cor=cor)
        largura_cm = altura_cm * larg_px / alt_px
        if largura_max and largura_cm > largura_max:  # reduz para caber no cartão
            altura_cm *= largura_max / largura_cm; largura_cm = largura_max
        sl.shapes.add_picture(str(destino), cm(x), cm(y), cm(largura_cm), cm(altura_cm))
        return largura_cm

    def cartao(sl, x, y, w, h, titulo, itens, fundo=TINTA2, cor_titulo=VIOL_SUAVE, tam=13.5, icone_nome=None, cor_icone=VIOL):
        forma(sl, x, y, w, h, fill=fundo, raio_cm=0.4)
        dx = 0
        if icone_nome:
            icone(sl, icone_nome, x + 0.55, y + 0.5, 1.1, cor_icone); dx = 1.4
        texto(sl, x + 0.6 + dx, y + 0.5, w - 1.2 - dx, 1.1, titulo, tam=17, negrito=True, cor=cor_titulo,
              ancora=MSO_ANCHOR.MIDDLE, espaco=0)
        texto(sl, x + 0.6, y + 1.95, w - 1.2, h - 2.3, [[(it, {})] for it in itens], tam=tam, cor="E4E6EE", espaco=5)

    P = "⟪após a coleta⟫"

    # ---------- dados das tabelas de resultados (nada digitado à mão) ----------
    cap6, cap7s, cap10e, cap10s = "\n".join(ler_glob("cap6_tarefas_*.md")), ler_glob("cap7_*.md"), ler("cap10_ensaio_cego.md"), ler("cap10_speedup.md")
    frota, normal, rnfs = ler("cap9_frota.md"), ler("reconciliacao_normal.md"), ler_glob("rnf_*.md")
    def aparelho_do_titulo(t):
        m = re.search(r"^# .*\(([^()]+)\)\s*$", t or "", flags=re.M)
        return APARELHOS.get(m.group(1), m.group(1)) if m else "?"
    # Cap. 6: (aparelho, carga, U, conclusão, prazos perdidos) de cada janela de 60 s, um arquivo por aparelho.
    conclusoes = []
    for t in ler_glob("cap6_tarefas_*.md"):
        for c, u, e, pp in re.findall(r"\*\*Carga: ([^*]+)\*\*.*?Utilização U = [^=]+= ([\d.]+);.*?"
                                      r"\*\*Conclusão: o conjunto (é escalonável|NÃO é escalonável)\*\*.*?"
                                      r"Prazos perdidos medidos: (\d+)", t, flags=re.S):
            conclusoes.append((aparelho_do_titulo(t), c, u, e, pp))
    # Cap. 10: f do ajuste de Amdahl de cada aparelho (linha "ajuste" da tabela).
    fracoes = [(APARELHOS.get(m.group(1).split(" (")[0], m.group(1)), m.group(2))
               for m in re.finditer(r"^\| ([^|]+?) \| ajuste \|.*?\*\*f = ([\d.]+)\*\*", cap10s or "", flags=re.M)]
    # IMU: calibração parada do giroscópio (imu_rumo_<aparelho>.md).
    calibracoes = []
    for t in ler_glob("imu_rumo_*.md"):
        m = re.search(r"\(([^/()]+)/giro_[^)]*\): (\d+) incrementos.*?Viés ([-\d.]+) °/h.*?σ₁ₛ = ([\d.]+)°", t, flags=re.S)
        if m:
            calibracoes.append((APARELHOS.get(m.group(1), m.group(1)), m.group(2), m.group(3), m.group(4)))
    bss = [(aparelho_do_titulo(t), achar(t, r"Brier skill score\): \*\*([^*]+)\*\*")) for t in cap7s]
    motores = []
    for cab, linhas in tabelas(cap10e):
        if any("Contatos aproveitados" in c for c in cab):
            motores = [l for l in linhas if not l[0].startswith("busca contínua")]
            break
    veredito = achar(cap10e, r"\*\*Por esse critério, nestes dados o modelo (agregou|não agregou)\*\*")
    fracao = achar(cap10s, r"\*\*f = ([\d.]+)\*\*")
    fusao = re.findall(r"Depois da fusão:\*\* (\d+) chegada\(s\) viraram (\d+) alerta", frota or "")
    # Caminhos (vias) do primeiro alerta fundido: tabela "| Alerta | Chegadas | SOS distintos | Vias |".
    vias_fusao = achar(frota, r"\| Alerta \| Chegadas \| SOS distintos \| Vias \|\n\|[-|]+\|\n\| \d+ \| \d+ \| \d+ \| (\d+) \|")
    derivas = []
    for cab, linhas in tabelas(frota):
        if "Deriva (ppm)" in cab:
            j = cab.index("Deriva (ppm)")
            derivas += [l[j] for l in linhas if len(l) > j and l[j] not in ("", "—")]
    s_rob = None
    for cab, linhas in tabelas(normal):
        for l in linhas:
            if l and l[0].startswith("Desvio robusto"):
                s_rob = l[-1]
    gamma_m = None
    for cab, linhas in tabelas(normal):
        for l in linhas:
            if l and l[0].startswith("γ/m"):
                gamma_m = l[-1]
    transicoes = [(aparelho_do_titulo(t), achar(t, r"Transições do nível térmico: (\d+)")) for t in rnfs]
    transicoes = sorted([x for x in transicoes if x[1] is not None], key=lambda x: -int(x[1]))
    # Deriva por par de aparelhos (o primeiro valor de cada par, na ordem das pastas), com o nome de cada nó.
    pares_deriva = []
    for sec in re.split(r"^## ", frota or "", flags=re.M)[1:]:
        dono = APARELHOS.get(sec.split("\n", 1)[0].strip(), sec.split("\n", 1)[0].strip())
        for cab, linhas in tabelas(sec):
            if "Deriva (ppm)" in cab:
                j = cab.index("Deriva (ppm)")
                for l in linhas:
                    viz = NOS.get(l[0], l[0])
                    par = frozenset((dono, viz))
                    if len(l) > j and l[j] not in ("", "—") and par not in [q for q, _ in pares_deriva]:
                        pares_deriva.append((par, f"{dono}–{viz} {l[j]}"))

    def br(v):
        return v.replace(".", ",") if isinstance(v, str) else v

    # ---------- 1 — título ----------
    sl = prs.slides.add_slide(vazio)
    f = sl.background.fill; f.solid(); f.fore_color.rgb = rgb(TINTA)
    logo = RAIZ / "rastro-logo-kit/logo/rastro-simbolo-branco-1024.png"
    if logo.exists():
        sl.shapes.add_picture(str(logo), cm(1.6), cm(1.5), height=cm(2.2))
    texto(sl, 1.6, 4.9, 30, 2.4, "Rastro", tam=60, cor=BRANCO, negrito=True, espaco=0)
    texto(sl, 1.6, 7.35, 30, 1.4, "aprende, decide, cifra e coopera, sem nuvem", tam=28, cor=VIOL_SUAVE, espaco=0)
    texto(sl, 1.6, 9.0, 30, 0.9, f"Apresentação Final · AV2 · GAT108 Automação Avançada · UFLA · {DATA_APRESENTACAO}",
          tam=16, cor=CINZA_CLARO, espaco=0)
    texto(sl, 1.6, 10.5, 30, 0.9, "Juliano Cesar Ferreira Ramos  ·  Andre Bueno Ocanha  ·  João Paulo Silva",
          tam=18, cor=BRANCO, espaco=0)
    for i, (bloco, minutos, fundo_c) in enumerate([("Fundamentação", "8 min", VIOL), ("MVP ao vivo", "9 min", VERDE_),
                                                    ("Resultados", "5 min", TINTA2)]):
        x = 1.6 + i * 10.35
        forma(sl, x, 13.9, 9.85, 2.0, fill=fundo_c, raio_cm=0.4)
        linhas = [[(f"{bloco} · {minutos}", {"negrito": True, "tam": 16})],
                  [(APRESENTADORES.get(bloco) or "⟪quem apresenta⟫", {"tam": 13, "cor": "E4E6EE"})]]
        texto(sl, x + 0.6, 13.9, 8.7, 2.0, linhas, cor=BRANCO, ancora=MSO_ANCHOR.MIDDLE, espaco=2)
    texto(sl, 1.6, 16.5, 30, 0.7, "22 min de exposição e 8 min de arguição", tam=12, cor=CINZA_CLARO, espaco=0)

    # ---------- 2 — o nó inteiro ----------
    sl = base("Do sensor ao alerta, tudo no aparelho", "Fundamentação", 2)
    camadas = [("1 · Aquisição em tempo real", "satelite", "GNSS a 1 s, acelerômetro e giroscópio a 50 Hz; reconciliação; seta até o SOS", VIOL),
               ("2 · Aprendizado online", "cerebro", "uma observação por minuto; lugares e chance de contato em 434 valores fixos", VERDE_),
               ("3 · Agente", "alvo", "a cada 30 s escolhe quanto procurar vizinhos; regras ou modelo local; abstenção", TINTA)]
    for i, (t, ic, d, c) in enumerate(camadas):
        y = 4.1 + i * 4.3
        forma(sl, 1.6, y, 19.0, 3.6, fill=VIOL_CLARO if i == 0 else (VERDE_CLARO if i == 1 else "ECEDF2"), raio_cm=0.4)
        icone(sl, ic, 2.2, y + 0.6, 1.5, c)
        texto(sl, 4.2, y + 0.45, 15.9, 3.0, [[(t, {"negrito": True, "tam": 19})], [(d, {"cor": CINZA, "tam": 14.5})]], espaco=3)
    texto(sl, 1.6, 16.8, 19, 0.9, "O agente fecha a malha: muda a busca do rádio e o período do GNSS da camada 1.",
          tam=13.5, cor=VIOL, negrito=True, espaco=0)
    lados = [("Cifra", "cadeado", "AES-256-GCM; chave no Keystore"), ("Frota", "rede", "relógio entre vizinhos; SOS fundido"),
             ("Malha térmica", "alerta", "a temperatura limita rádio, GNSS e inferência")]
    for i, (t, ic, d) in enumerate(lados):
        y = 4.1 + i * 4.3
        forma(sl, 21.4, y, 10.87, 3.6, fill=TINTA2, raio_cm=0.4)
        icone(sl, ic, 22.0, y + 0.6, 1.4, VIOL)
        texto(sl, 23.8, y + 0.5, 8.0, 3.0, [[(t, {"negrito": True, "tam": 18, "cor": BRANCO})], [(d, {"cor": "E4E6EE", "tam": 13.5})]], espaco=3)

    # ---------- 3 — tempo real ----------
    sl = base("Dez tarefas periódicas: quem cumpre o prazo", "Fundamentação", 3)
    tarefas = [("acelerômetro", "20 ms", "rastro-imu-50hz"), ("giroscópio", "20 ms", "rastro-orientacao"),
               ("consumidor IMU", "1 s", "taxa fixa"), ("registro", "1 s", "taxa fixa"), ("fixo GNSS", "1 s", "principal"),
               ("presença", "5 s", "principal"), ("controle térmico", "10 s", "rastro-av2"), ("agente", "30 s", "rastro-av2"),
               ("relógio da frota", "30 s", "rastro-av2"), ("aprendizado", "60 s", "rastro-av2")]
    forma(sl, 1.6, 4.0, 13.4, 13.4, fill="F4F5F9", raio_cm=0.4)
    texto(sl, 2.2, 4.4, 12.4, 0.8, [[("Tarefa", {"negrito": True}), ("        T = D        thread", {"negrito": True, "cor": CINZA})]], tam=13, espaco=0)
    for i, (t, p, th) in enumerate(tarefas):
        y = 5.35 + i * 1.18
        destaque = th == "rastro-av2"
        texto(sl, 2.2, y, 5.6, 1.0, t, tam=13.5, cor=VIOL if destaque else TINTA, negrito=destaque, espaco=0)
        texto(sl, 7.7, y, 2.3, 1.0, p, tam=13.5, cor=TINTA, espaco=0)
        texto(sl, 10.1, y, 4.8, 1.0, th, tam=12, cor=CINZA, espaco=0)
    forma(sl, 15.7, 4.0, 16.57, 7.3, fill=TINTA, raio_cm=0.4)
    texto(sl, 16.3, 4.4, 15.4, 0.7, "Tempo de resposta (Rate Monotonic, com bloqueio)", tam=13, cor=VIOL_SUAVE, negrito=True, espaco=0)
    imagem_formula(sl, r"R_i = C_i + B_i + \sum_{j \in hp(i)} \left\lceil \frac{R_i}{T_j} \right\rceil C_j", 16.3, 5.4, 2.1, nome="rta", largura_max=15.4)
    texto(sl, 16.3, 7.9, 15.4, 3.3, [[("Cᵢ", {"negrito": True, "cor": VIOL_SUAVE}), ("  tempo de execução máximo medido   ", {"cor": "E4E6EE"}),
                                       ("Tⱼ", {"negrito": True, "cor": VIOL_SUAVE}), ("  período", {"cor": "E4E6EE"})],
                                      [("Bᵢ", {"negrito": True, "cor": VIOL_SUAVE}), ("  bloqueio: maior C de menor prioridade na mesma thread", {"cor": "E4E6EE"})],
                                      [("hp(i)", {"negrito": True, "cor": VIOL_SUAVE}), ("  tarefas de período menor; escalonável se Rᵢ ≤ Dᵢ", {"cor": "E4E6EE"})]],
          tam=12.5, espaco=4)
    texto(sl, 15.7, 11.8, 16.57, 3.2, [[("Mais perto do prazo: o controle térmico. ", {"negrito": True, "cor": VIOL}),
                                        ("O agente pode segurar a thread rastro-av2 por até 8 s esperando o modelo; o controle, de 10 s, espera junto.", {})]],
          tam=15, espaco=0)
    texto(sl, 15.7, 14.6, 16.57, 2.8, [[("Descartado: ", {"negrito": True}),
                                        ("corrotinas no agente (D-02). O cancelamento delas também não para a chamada nativa do modelo, e não temos a biblioteca: ficou um executor de uma thread com Future.get(8 s) (D-35).", {"cor": CINZA})]],
          tam=13, espaco=0)

    # ---------- 4 — aprendizado ----------
    sl = base("Aprender onde e quando aparecem vizinhos", "Fundamentação", 4)
    texto(sl, 1.6, 3.9, 30.6, 1.4, [[("Procurar vizinhos gasta bateria. Se o nó sabe ", {}), ("onde e quando", {"negrito": True, "cor": VIOL}),
                                      (" costuma haver alguém, procura menos onde ninguém aparece.", {})]], tam=17)
    forma(sl, 1.6, 5.7, 15.2, 6.3, fill=TINTA, raio_cm=0.4)
    texto(sl, 2.2, 6.1, 14, 0.7, "Uma célula: lugar × faixa de 4 h × tipo de dia", tam=13, cor=VIOL_SUAVE, negrito=True, espaco=0)
    imagem_formula(sl, r"p \leftarrow p + \eta\,(x - p),\quad \eta = \max\left(\frac{1}{n},\ 0{,}05\right)", 2.2, 7.1, 1.7, nome="eta", largura_max=14.0)
    texto(sl, 2.2, 9.2, 14, 2.6, [[("p", {"negrito": True, "cor": VIOL_SUAVE}), ("  chance de haver vizinho na célula   ", {"cor": "E4E6EE"}),
                                    ("x", {"negrito": True, "cor": VIOL_SUAVE}), ("  1 se houve neste minuto", {"cor": "E4E6EE"})],
                                   [("n", {"negrito": True, "cor": VIOL_SUAVE}), ("  observações da célula; o piso de 0,05 esquece devagar uma rotina que mudou", {"cor": "E4E6EE"})]],
          tam=12.5, espaco=4)
    itens = [("lugar", "Lugares pelo líder: raio de 75 m, no máximo 16; O(16) por observação."),
             ("regua", "17 × 6 × 2 = 204 células, mais faixas e total: 434 valores do 1º ao último dia."),
             ("bateria", "Só minutos com busca contínua ensinam “sem contato” (modo coleta)."),
             ("cadeado", "Posição num plano anônimo: origem e rotação cifradas no aparelho.")]
    for i, (ic, d) in enumerate(itens):
        y = 5.8 + i * 1.6
        icone(sl, ic if (ICONES / f"{ic}.png").exists() else "mapa", 17.6, y, 1.2, VERDE_)
        texto(sl, 19.2, y + 0.05, 13, 1.5, d, tam=14, espaco=0)
    forma(sl, 1.6, 12.6, 30.67, 4.8, fill=VERDE_CLARO, raio_cm=0.4)
    texto(sl, 2.2, 12.95, 14, 0.8, "Validação cega", tam=16, negrito=True, cor=VERDE_, espaco=0)
    texto(sl, 2.2, 13.9, 14.5, 3.4, "Treino: 28/11 a 01/12. corte.txt comitado antes de avaliar; nos dias retidos o modelo fica congelado e prevê cada minuto antes de vê-lo.",
          tam=13.5, espaco=0)
    imagem_formula(sl, r"\mathrm{BSS} = 1 - \frac{\mathrm{BS}_{modelo}}{\mathrm{BS}_{base}},\quad \mathrm{BS} = \frac{1}{N}\sum_k (p_k - x_k)^2",
                   17.2, 13.1, 1.6, cor="#0D0F14", nome="bss", largura_max=14.6)
    texto(sl, 17.2, 15.0, 14.7, 2.3, "Base: prever sempre a frequência de contato do treino. BSS > 0: o modelo prevê melhor que essa constante.",
          tam=13, cor=CINZA, espaco=0)

    # ---------- 5 — agente ----------
    sl = base("O agente é código; o modelo é peça", "Fundamentação", 5)
    etapas = [("Percepção", "olho", "movimento, bateria, temperatura, chance de contato, vizinhos"),
              ("Motor", "cerebro", "modelo local (8 s) ou RuleEngine"),
              ("Validador", "ok", "JSON, ferramenta do catálogo, perfil válido"),
              ("Ferramenta", "rede", "perfil do rádio e do GNSS")]
    for i, (t, ic, d) in enumerate(etapas):
        x = 1.6 + i * 7.85
        forma(sl, x, 4.0, 7.0, 4.6, fill=VIOL_CLARO, raio_cm=0.4)
        icone(sl, ic if (ICONES / f"{ic}.png").exists() else "fluxo", x + 0.5, 4.45, 1.3, VIOL)
        texto(sl, x + 0.5, 6.0, 6.1, 2.6, [[(t, {"negrito": True, "tam": 17})], [(d, {"cor": CINZA, "tam": 12.5})]], espaco=2)
        if i < 3:
            seta(sl, x + 7.05, 6.3, x + 7.8, 6.3, cor=VIOL)
    forma(sl, 1.6, 9.2, 15.0, 8.2, fill=TINTA, raio_cm=0.4)
    texto(sl, 2.2, 9.6, 13.8, 0.8, "Recuo seguro e abstenção", tam=16, negrito=True, cor=VIOL_SUAVE, espaco=0)
    texto(sl, 2.2, 10.7, 13.8, 6.5, [["Tempo estourado, saída inválida, exceção ou modelo ainda ocupado: o ciclo sai das regras, e o registro diz qual recuo foi."],
                                      ["Desligar o modelo no painel: o próximo ciclo já é das regras; rádio e SOS seguem."],
                                      ["Evidência fraca (menos de 10 amostras e sensores mudos): declarar_evidencia_insuficiente, perfil seguro NORMAL."],
                                      ["Abstenção por limiar, sem a garantia de cobertura da predição conforme."]], tam=13.5, cor="E4E6EE", espaco=7)
    forma(sl, 17.3, 9.2, 14.97, 8.2, fill=AMARELO, raio_cm=0.4)
    texto(sl, 17.9, 9.6, 13.8, 0.8, "Onde discordamos do paper", tam=16, negrito=True, cor="6B4E00", espaco=0)
    texto(sl, 17.9, 10.7, 13.8, 6.5, [["O paper trata “não saber” como resposta válida e segura (seção 7 e A.7)."],
                                       ["Numa malha fechada não existe “não agir”: o rádio fica em algum perfil, e cada perfil custa bateria ou perde contato."],
                                       ["Por isso a abstenção tem um perfil seguro escolhido por nós, e a taxa de abstenção é métrica do ensaio, não virtude."]],
          tam=13.5, cor="4A3A00", espaco=7)

    # ---------- 6 — cifra, frota e malha térmica ----------
    sl = base("Cifra, relógio entre nós e malha térmica", "Fundamentação", 6)
    cartao(sl, 1.6, 4.0, 10.0, 13.4, "Cifra autenticada", [
        "AES-256-GCM linha a linha nos registros com posição.",
        "IV de 12 bytes novo a cada linha, sorteado pelo Keystore: repetir IV com a mesma chave revela o XOR das linhas e permite forjar a etiqueta.",
        "Nome do arquivo como dado autenticado.",
        "Chave no AndroidKeyStore, não exportável.",
        "Em claro, só o que não tem posição nem identidade (AMEACAS.md)."], icone_nome="cadeado", tam=12.5)
    forma(sl, 12.1, 4.0, 10.0, 13.4, fill=TINTA2, raio_cm=0.4)
    icone(sl, "relogio", 12.65, 4.5, 1.1, VIOL)
    texto(sl, 14.1, 4.5, 7.5, 1.1, "Relógio e SOS fundido", tam=17, negrito=True, cor=VIOL_SUAVE, ancora=MSO_ANCHOR.MIDDLE, espaco=0)
    imagem_formula(sl, r"\theta = \frac{(t_1 - t_0) + (t_2 - t_3)}{2}", 12.7, 6.0, 1.6, nome="ntp", largura_max=8.9)
    texto(sl, 12.7, 7.9, 8.9, 9.3, [["t₀, t₃: envio e chegada no relógio local; t₁, t₂: chegada e resposta no do vizinho; θ: diferença; erro ≤ atraso/2."],
                                     ["Deriva: inclinação de θ × tempo, em ppm."],
                                     ["Mesmo SOS = mesma origem e emissão corrigida a até 2 min; posição pela média com peso 1/σ²."],
                                     ["Não é consenso bizantino: a origem pode mentir sobre si."]], tam=12.5, cor="E4E6EE", espaco=6)
    cartao(sl, 22.6, 4.0, 9.67, 13.4, "Malha térmica", [
        "Grandeza: temperatura da bateria, a cada 10 s.",
        "40 °C: teto NORMAL e GNSS a 5 s.",
        "45 °C: teto ECONÔMICO, GNSS a 30 s, inferência pausada.",
        "Volta só 2 °C abaixo (histerese).",
        "Bateria até 15%: econômico e inferência pausada."], icone_nome="alerta", tam=12.5)

    # ---------- 7 — IMU e matrizes ----------
    sl = base("A IMU inteira, e o que são as matrizes", "Fundamentação", 7)
    forma(sl, 1.6, 4.0, 11.6, 13.4, fill=TINTA, raio_cm=0.4)
    texto(sl, 2.2, 4.4, 10.5, 0.8, "Seta até quem pediu socorro", tam=15, negrito=True, cor=VIOL_SUAVE, espaco=0)
    imagem_formula(sl, r"\alpha = \beta - (\psi + D)", 2.2, 5.6, 1.5, nome="seta")
    texto(sl, 2.2, 7.5, 10.4, 4.0, [[("β", {"negrito": True, "cor": VIOL_SUAVE}), ("  azimute até o SOS", {"cor": "E4E6EE"})],
                                     [("ψ", {"negrito": True, "cor": VIOL_SUAVE}), ("  rumo magnético do aparelho (vetor de rotação)", {"cor": "E4E6EE"})],
                                     [("D", {"negrito": True, "cor": VIOL_SUAVE}), ("  declinação magnética do lugar", {"cor": "E4E6EE"})],
                                     [("α", {"negrito": True, "cor": VIOL_SUAVE}), ("  ângulo na tela; funciona parado", {"cor": "E4E6EE"})]], tam=12.5, espaco=4)
    texto(sl, 2.2, 11.9, 10.4, 0.8, "Restrição de rumo (giroscópio)", tam=15, negrito=True, cor=VIOL_SUAVE, espaco=0)
    imagem_formula(sl, r"\theta(k+1) - \theta(k) - \Delta\psi_k = 0", 2.2, 13.0, 1.3, nome="rumo", largura_max=10.4)
    if calibracoes:
        a_c, n_c, v_c, s_c = calibracoes[0]
        frase_cal = (f"Calibração parada ({a_c}, {n_c} incrementos de 1 s): viés {br(v_c).replace('-', '−')} °/h; "
                     f"σ₁ₛ (desvio do giro em 1 s) = {br(s_c)}°, histograma ≈ curva normal.")
    else:
        frase_cal = "σ do giro de 10 min parado, comparado com a curva normal."
    texto(sl, 2.2, 14.6, 10.4, 2.6, "θ: rumo do GNSS no fixo k; Δψ: giro do giroscópio entre os fixos. " + frase_cal,
          tam=12, cor="E4E6EE", espaco=0)
    # A matriz A de três fixos, desenhada célula a célula.
    texto(sl, 13.9, 4.0, 18.4, 1.3, [[("A: uma linha por restrição, uma coluna por medida. ", {"negrito": True}),
                                      ("Três fixos, quatro medidas cada.", {"cor": CINZA})]], tam=14, espaco=0)
    nomes = ["pE", "pN", "vE", "vN"] * 3
    valores = [[-1, 0, "-h₁", 0, 1, 0, "-h₁", 0, 0, 0, 0, 0], [0, -1, 0, "-h₁", 0, 1, 0, "-h₁", 0, 0, 0, 0],
               [0, 0, 0, 0, -1, 0, "-h₂", 0, 1, 0, "-h₂", 0], [0, 0, 0, 0, 0, -1, 0, "-h₂", 0, 1, 0, "-h₂"]]
    rotulos = ["leste 1→2", "norte 1→2", "leste 2→3", "norte 2→3"]
    x0, y0, lc, hc = 17.1, 6.3, 1.25, 1.15
    for g in range(3):
        forma(sl, x0 + g * 4 * lc + 0.03, y0 - 1.0, 4 * lc - 0.06, 0.45, fill=[VIOL, VERDE_, TINTA2][g], raio_cm=0.15)
        texto(sl, x0 + g * 4 * lc, y0 - 1.03, 4 * lc, 0.5, f"fixo {g + 1}", tam=10, cor=BRANCO, negrito=True, alinh=PP_ALIGN.CENTER, espaco=0)
    for c, n in enumerate(nomes):
        texto(sl, x0 + c * lc, y0 - 0.5, lc, 0.45, f"{n}{c // 4 + 1}", tam=9, cor=CINZA, alinh=PP_ALIGN.CENTER, espaco=0)
    for r, linha in enumerate(valores):
        texto(sl, 13.9, y0 + r * hc + 0.3, 3.1, 0.6, rotulos[r], tam=11, cor=TINTA, espaco=0)
        for c, v in enumerate(linha):
            cheio = v != 0
            forma(sl, x0 + c * lc + 0.04, y0 + r * hc + 0.04, lc - 0.08, hc - 0.08,
                  fill=(VIOL_CLARO if isinstance(v, str) else ("DCD6FB" if cheio else "F4F5F9")), raio_cm=0.12)
            if cheio:
                txt = v if isinstance(v, str) else ("+1" if v > 0 else "−1")
                texto(sl, x0 + c * lc, y0 + r * hc, lc, hc, txt.replace("-", "−"), tam=11, negrito=True, cor=TINTA,
                      alinh=PP_ALIGN.CENTER, ancora=MSO_ANCHOR.MIDDLE, espaco=0)
    texto(sl, 13.9, 11.2, 18.4, 1.0, "hₖ = Δtₖ/2. Linha 1: pE2 − pE1 − h₁(vE1 + vE2) = r₁, a restrição leste entre os fixos 1 e 2.",
          tam=12, cor=CINZA, espaco=0)
    forma(sl, 13.9, 12.5, 18.37, 4.9, fill=TINTA, raio_cm=0.4)
    imagem_formula(sl, r"V = A\,\Sigma\,A^{T},\qquad \hat{y} = y - \Sigma A^{T} V^{-1} A\,y", 14.5, 12.9, 1.45, nome="wls", largura_max=17.2)
    texto(sl, 14.5, 14.65, 17.2, 2.6, [["Σ: confiança em cada medida (acurácia do receptor), um bloco 4 × 4 por fixo."],
                                        ["V: quanto cada restrição pode errar só pelo ruído. V⁻¹A y: quanto cada uma puxa; Σ faz a medida mais incerta mover mais."]],
          tam=12, cor="E4E6EE", espaco=3)

    # ---------- 8 — MVP ao vivo ----------
    sl = base("Ao vivo: o caminho do dado, e uma falha de propósito", "MVP ao vivo", 8)
    passos = [("mapa", "Lugares descobertos e a previsão de contato num dia retido"),
              ("registro", "Agente decidindo, com o JSON da chamada de ferramenta na tela"),
              ("cpuoff", "Desligar o modelo em execução: a decisão seguinte sai das regras"),
              ("pergunta", "Falha provocada: percepção sem evidência e o agente se abstém"),
              ("cadeado", "Registro cifrado e o mesmo registro decifrado"),
              ("alerta", "Malha térmica: limite rebaixado, nível sobe e o perfil é limitado"),
              ("rede", "Três aparelhos: diferença de relógio e um SOS que chega por dois caminhos vira um alerta"),
              ("alvo", "Seta até quem pediu socorro, girando com o aparelho")]
    for i, (ic, d) in enumerate(passos):
        col, lin = i // 4, i % 4
        x, y = 1.6 + col * 15.6, 4.1 + lin * 3.35
        forma(sl, x, y, 15.07, 2.9, fill=VERDE_CLARO, raio_cm=0.4)
        icone(sl, ic if (ICONES / f"{ic}.png").exists() else "play", x + 0.5, y + 0.6, 1.6, VERDE_)
        texto(sl, x + 2.6, y + 0.35, 12.0, 2.3, [[(f"{i + 1}. ", {"negrito": True, "cor": VERDE_}), (d, {})]], tam=15,
              ancora=MSO_ANCHOR.MIDDLE, espaco=0)

    # ---------- 9 — resultados I ----------
    sl = base("Resultados: prazos, predição e a curva normal", "Resultados", 9, escuro=True)
    forma(sl, 1.6, 4.0, 9.8, 13.4, fill=TINTA2, raio_cm=0.4)
    icone(sl, "tempo", 2.2, 4.5, 1.2, VIOL)
    texto(sl, 3.8, 4.5, 7.2, 1.2, "Escalonabilidade", tam=17, negrito=True, cor=BRANCO, ancora=MSO_ANCHOR.MIDDLE, espaco=0)
    if conclusoes:
        rotulo_carga = {"sem_carga": "sem carga", "carga_4_threads": "com carga"}
        linhas_c, dono_ant = [], None
        for a, c, u, e, pp in conclusoes[:4]:
            if a != dono_ant:
                linhas_c.append([(a, {"negrito": True, "cor": VIOL_SUAVE})]); dono_ant = a
            linhas_c.append([(f"{rotulo_carga.get(c, c)}: ", {"negrito": True, "cor": BRANCO}),
                             (f"U = {br(u)} · {pp} perdido(s)" + ("" if e == "é escalonável" else " · NÃO escalonável"), {"cor": "E4E6EE"})])
        if all(x[3] == "é escalonável" for x in conclusoes[:4]):
            linhas_c.append([("Todas escalonáveis: R ≤ D em cada tarefa.", {"negrito": True, "cor": BRANCO})])
    else:
        linhas_c = [[(P, {})]]
    texto(sl, 2.2, 6.2, 8.6, 6.2, linhas_c, tam=13, espaco=3)
    texto(sl, 2.2, 12.6, 8.6, 4.6, "Janelas de 60 s; com carga = 4 threads de reconciliação em laço. Rᵢ com o C máximo medido; "
          "os prazos perdidos são contados no aparelho, da liberação nominal ao fim.",
          tam=12, cor=CINZA_CLARO, espaco=0)
    forma(sl, 11.9, 4.0, 8.6, 13.4, fill=TINTA2, raio_cm=0.4)
    icone(sl, "grafico", 12.5, 4.5, 1.2, VERDE_)
    texto(sl, 14.1, 4.5, 6.0, 1.2, "Predição", tam=17, negrito=True, cor=BRANCO, ancora=MSO_ANCHOR.MIDDLE, espaco=0)
    texto(sl, 12.5, 6.3, 7.5, 6.0, [[("BSS nos dias retidos", {"cor": CINZA_CLARO, "tam": 13})]] +
          ([[(f"{a}: ", {"tam": 18, "cor": CINZA_CLARO}), (br(b) or P, {"negrito": True, "tam": 28, "cor": BRANCO})] for a, b in bss][:3] or [[(P, {})]]), espaco=4)
    texto(sl, 12.5, 12.6, 7.5, 4.6, "Ganho sobre prever sempre a frequência do treino; separação congelada em corte.txt.", tam=12,
          cor=CINZA_CLARO, espaco=0)
    png = svg_para_png(RES2 / "reconciliacao_normal.svg", tmp / "normal.png")
    forma(sl, 21.0, 4.0, 11.27, 13.4, fill=BRANCO, raio_cm=0.4)
    if png:
        sl.shapes.add_picture(str(png), cm(21.3), cm(4.4), cm(10.67))
        texto(sl, 21.5, 11.0, 10.3, 6.2, [[("Desvio robusto de z: ", {"negrito": True}), (br(s_rob) or P, {"negrito": True, "cor": VIOL})],
                                          [("γ/m médio: ", {"negrito": True}), (br(gamma_m) or P, {"negrito": True, "cor": VIOL})],
                                          ["Abaixo de 1: a restrição compara fixos vizinhos, e a parte lenta do erro do GNSS se cancela."]],
              tam=12.5, cor=TINTA, espaco=5)
    else:
        texto(sl, 21.6, 8.0, 10, 2, P, tam=16, espaco=0)

    # ---------- 10 — resultados II ----------
    sl = base("Resultados: ensaio cego, speedup e frota", "Resultados", 10, escuro=True)
    forma(sl, 1.6, 4.0, 17.4, 9.0, fill=TINTA2, raio_cm=0.4)
    texto(sl, 2.2, 4.4, 16.4, 0.8, "Ensaio cego nos dias retidos (mesmos dados)", tam=16, negrito=True, cor=BRANCO, espaco=0)
    cab = ["Motor", "Contatos ↑", "Energia ↓", "Abstenção", "p95 (ms)"]
    larguras = [5.4, 2.8, 2.6, 2.8, 2.6]
    xs = [2.2]
    for w in larguras[:-1]:
        xs.append(xs[-1] + w)
    for j, c in enumerate(cab):
        texto(sl, xs[j], 5.6, larguras[j], 0.7, c, tam=12, negrito=True, cor=VIOL_SUAVE, espaco=0)
    if motores:
        for i, l in enumerate(motores[:3]):
            vals = [l[0][:22], l[2], l[3], l[4], l[5]]
            for j, v in enumerate(vals):
                texto(sl, xs[j], 6.6 + i * 1.1, larguras[j], 0.9, v, tam=14, cor=BRANCO, negrito=(j == 0), espaco=0)
    else:
        texto(sl, 2.2, 6.6, 16, 1, P, tam=14, espaco=0)
    texto(sl, 2.2, 10.3, 16.4, 2.6, [[("O modelo agregou? ", {"negrito": True, "cor": VIOL_SUAVE}),
                                      ((veredito or P) if veredito is None else ("sim, pelo critério fixado antes da coleta" if veredito == "agregou"
                                                                                 else "não, pelo critério fixado antes da coleta"), {"negrito": True, "cor": BRANCO})],
                                     [("Critério: eficiência ≥ 5% maior sem perder mais de 5 pontos de contatos.", {"cor": CINZA_CLARO, "tam": 12})]],
          tam=14, espaco=3)
    png = svg_para_png(RES2 / "cap10_speedup.svg", tmp / "speedup.png")
    forma(sl, 19.5, 4.0, 12.77, 9.0, fill=BRANCO, raio_cm=0.4)
    if png:
        sl.shapes.add_picture(str(png), cm(19.8), cm(4.3), cm(12.17))
    else:
        texto(sl, 20.1, 7.5, 11.5, 1.0, "speedup " + P, tam=15, espaco=0)
    frase_f = (" · ".join(f"{a} {br(v)}" for a, v in fracoes) if fracoes else (f"f = {br(fracao)}" if fracao else P))
    texto(sl, 19.8, 11.9, 12.2, 0.9, [[("Fração paralelizável f: ", {"negrito": True}), (frase_f, {"negrito": True, "cor": VIOL})]],
          tam=13.5, cor=TINTA, espaco=0)
    forma(sl, 1.6, 13.5, 30.67, 3.9, fill=TINTA2, raio_cm=0.4)
    icone(sl, "rede", 2.2, 14.1, 1.3, VIOL)
    if fusao:
        n_cheg, n_al = fusao[0]
        frase_fusao = (f"{n_cheg} chegada{'s' if n_cheg != '1' else ''}"
                       + (f" por {vias_fusao} caminhos" if vias_fusao and vias_fusao != "1" else "")
                       + f" viraram {n_al} alerta{'s' if n_al != '1' else ''}")
    else:
        frase_fusao = P
    # Só os pares medidos por dias (o primeiro de cada par); os testes curtos ficam na tabela do relatório.
    frase_deriva = ("; ".join(br(t) for _, t in pares_deriva[:2]) + " ppm" if pares_deriva else P)
    frase_term = (" · ".join(f"{a} {n}" for a, n in transicoes[:3]) + " transições de nível" if transicoes else P)
    texto(sl, 4.0, 13.95, 27.8, 3.3, [[("Frota: ", {"negrito": True, "cor": VIOL_SUAVE}), (f"deriva {frase_deriva}; SOS: {frase_fusao}.", {"cor": BRANCO})],
                                       [("Malha térmica: ", {"negrito": True, "cor": VIOL_SUAVE}), (f"{frase_term}; ", {"cor": BRANCO}),
                                        ("TRL 4", {"negrito": True, "cor": BRANCO}), (" (5 parcial: falta área sem cobertura, com distâncias reais).", {"cor": CINZA_CLARO})]],
          tam=14.5, espaco=6)

    # ---------- 11 — limitações e camadas ----------
    sl = base("Limitações e o que o Rastro toma", "Resultados", 11, escuro=True)
    colunas = [("O que não funciona como gostaríamos", "pergunta", VERM, [
                    "Rotina que muda: no Juliano, o vizinho do treino sumiu depois do corte e a predição perdeu para a linha de base.",
                    "Sessão longa: a suspensão do celular contamina C e R; a cap. 6 usa janelas de 60 s com a tela ligada.",
                    "Abstenção por limiar, sem garantia de cobertura.",
                    "Android escalona por CFS: Rate Monotonic é o modelo, os prazos perdidos medidos são a prova.",
                    "SOS sem assinatura: a fusão confia na origem."]),
               ("Leitura em camadas", "camadas", VIOL, [
                    "Toma a inferência (L3): o modelo roda no celular, sem conta nem nuvem.",
                    "Toma em parte o aprendizado (L4): lugares e encontros no aparelho; o modelo não aprende.",
                    "Usa pesos prontos (L2); depende de chips e corpora (L1).",
                    "Fora das camadas: o Nearby (Play Services) e os blocos do mapa vêm de fora.",
                    "Internet removida das decisões: rastro de pessoa não sai do aparelho."])]
    for i, (t, ic, c, itens) in enumerate(colunas):
        x = 1.6 + i * 15.6
        forma(sl, x, 3.9, 15.07, 13.5, fill=TINTA2, raio_cm=0.4)
        icone(sl, ic, x + 0.6, 4.5, 1.2, c)
        texto(sl, x + 2.1, 4.5, 12.5, 1.2, t, tam=19, negrito=True, cor=BRANCO, ancora=MSO_ANCHOR.MIDDLE, espaco=0)
        for j, it in enumerate(itens):
            yy = 6.3 + j * 2.2
            forma(sl, x + 0.75, yy + 0.22, 0.32, 0.32, fill=c, tipo=MSO_SHAPE.OVAL)
            texto(sl, x + 1.45, yy, 13.1, 2.1, it, tam=14, cor="E4E6EE", espaco=0)

    APRES.mkdir(parents=True, exist_ok=True)
    pptx = APRES / "apresentacao_final_AV2.pptx"
    prs.save(str(pptx))
    _instalar_fonte()
    subprocess.run(["soffice", "--headless", "--convert-to", "pdf", "--outdir", str(APRES), str(pptx)], check=True,
                   capture_output=True)
    shutil.rmtree(tmp, ignore_errors=True)
    print("slides:", pptx, "e", pptx.with_suffix(".pdf"))


def _instalar_fonte():
    """No Linux, deixa a fonte do aplicativo visível ao LibreOffice (sem ela, a conversão troca a fonte)."""
    if sys.platform.startswith("linux") and FONTE.exists():
        destino = Path.home() / ".local/share/fonts"
        if not (destino / FONTE.name).exists():
            destino.mkdir(parents=True, exist_ok=True)
            shutil.copy(FONTE, destino / FONTE.name)
            subprocess.run(["fc-cache", "-f", str(destino)], capture_output=True)


if __name__ == "__main__":
    alvo = sys.argv[1] if len(sys.argv) > 1 else "tudo"
    if alvo in ("tudo", "relatorio"):
        gerar_relatorio()
    if alvo in ("tudo", "slides"):
        gerar_slides()
