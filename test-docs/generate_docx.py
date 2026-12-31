from docx import Document
from docx.shared import Pt
from docx.oxml.ns import qn
from pathlib import Path

out = Path(__file__).parent / "运维测试文档-核心交换机端口风暴复盘.docx"

title = "2026-12 核心交换机S5735端口风暴应急演练复盘（查重测试样本）"
body = (
    "故障时间 2026-12-20 10:15，综合楼南310机柜A-U12 华为 CloudEngine S5735-L24T4S "
    "交换机 CPU 利用率持续升高至 97%，业务网段出现大面积丢包。通过 display stp brief "
    "排查发现接入层两台交换机之间因新上线网线形成二层环路，生成树收敛异常并引发广播风暴。"
    "处置过程：1. 登录核心交换机执行 display cpu-usage 与 display stp brief 确认环路端口；"
    "2. 在接入层交换机端口 GigabitEthernet0/0/12 配置 stp edged-port enable 并 shutdown "
    "临时降级；3. 清理错误接线并恢复生成树，观察 CPU 回落至 18%；4. 补充接入端口环路检测配置 "
    "bpdu-protection 与 storm-control broadcast 阈值。复盘结论：新员工误接网线是根因，"
    "后续所有接入端口启用 BPDU 保护并纳入日常巡检。"
)

doc = Document()
normal = doc.styles["Normal"]
normal.font.name = "宋体"
normal.font.size = Pt(12)
normal._element.rPr.rFonts.set(qn("w:eastAsia"), "宋体")

heading = doc.add_heading(title, level=1)
for run in heading.runs:
    run.font.name = "宋体"
    run._element.rPr.rFonts.set(qn("w:eastAsia"), "宋体")

p = doc.add_paragraph(body)
p.paragraph_format.line_spacing = 1.5
p.paragraph_format.first_line_indent = Pt(24)

doc.core_properties.title = title
doc.core_properties.subject = "OpsGuard 查重测试样本"
doc.save(out)
print(out)
