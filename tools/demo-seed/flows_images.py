#!/usr/bin/env python3
"""Synthetic image and PDF generator for demo work-note attachments (ICARE-61 AGY flows).

Generates 20 realistic-looking synthetic assets (checklists, receipts, illustrations)
with prominent demo watermarks ('데모 견본 · 실제 효력 없음') into ~/.local/share/gcare-demo-assets/flows/.
No real human faces, no real organization logos, no real official templates.
"""
import math
from pathlib import Path
import pymupdf

FONT_FILE = '/System/Library/Fonts/AppleSDGothicNeo.ttc'
ASSETS_DIR = Path.home() / '.local/share/gcare-demo-assets/flows'


def ensure_dir():
    ASSETS_DIR.mkdir(parents=True, exist_ok=True)


def draw_watermark(page, text='데모 견본 · 실제 효력 없음'):
    # Draw large watermark across center
    w, h = page.rect.width, page.rect.height
    font_size = min(w, h) * 0.055
    # Diagonal watermark text
    rect = pymupdf.Rect(w * 0.05, h * 0.40, w * 0.95, h * 0.60)
    page.draw_rect(rect, color=(0.9, 0.2, 0.2), fill=(1.0, 0.92, 0.92), width=2)
    page.insert_font(fontname='korean_wm', fontfile=FONT_FILE)
    text_len = len(text) * font_size * 0.6
    x = max(10, (w - text_len) / 2)
    page.insert_text((x, h * 0.51), text, fontname='korean_wm', fontsize=font_size, color=(0.85, 0.1, 0.1))


def create_activity_log(filename, title, date_str, child_name, activities, width=900, height=1300):
    doc = pymupdf.open()
    page = doc.new_page(width=width, height=height)
    page.insert_font(fontname='korean', fontfile=FONT_FILE)

    # Background
    page.draw_rect(pymupdf.Rect(0, 0, width, height), fill=(0.98, 0.98, 0.99))
    # Border
    page.draw_rect(pymupdf.Rect(30, 30, width - 30, height - 30), color=(0.3, 0.4, 0.5), width=2)

    # Title box
    page.draw_rect(pymupdf.Rect(50, 50, width - 50, 130), fill=(0.88, 0.93, 0.98), color=(0.2, 0.4, 0.7), width=1.5)
    page.insert_text((70, 100), title, fontname='korean', fontsize=28, color=(0.1, 0.2, 0.5))

    # Meta table
    page.draw_rect(pymupdf.Rect(50, 150, width - 50, 240), color=(0.6, 0.6, 0.6), fill=(1.0, 1.0, 1.0), width=1)
    page.insert_text((70, 185), f"돌봄 일시: {date_str}", fontname='korean', fontsize=18, color=(0.2, 0.2, 0.2))
    page.insert_text((70, 215), f"대상 아동: {child_name} | 장소: 이용자 자택", fontname='korean', fontsize=18, color=(0.2, 0.2, 0.2))
    page.insert_text((450, 185), "담당 돌보미: 전문돌보미(데모)", fontname='korean', fontsize=18, color=(0.2, 0.2, 0.2))
    page.insert_text((450, 215), "기록 구분: 업무 메모 첨부용 활동표", fontname='korean', fontsize=18, color=(0.4, 0.4, 0.4))

    # Table Header
    y = 270
    page.draw_rect(pymupdf.Rect(50, y, width - 50, y + 40), fill=(0.92, 0.94, 0.96), color=(0.5, 0.5, 0.5), width=1)
    page.insert_text((70, y + 26), "시간", fontname='korean', fontsize=16, color=(0.2, 0.2, 0.2))
    page.insert_text((220, y + 26), "활동 내역 및 지도 내용", fontname='korean', fontsize=16, color=(0.2, 0.2, 0.2))
    page.insert_text((720, y + 26), "확인 상태", fontname='korean', fontsize=16, color=(0.2, 0.2, 0.2))

    # Table Rows
    y += 40
    for time_range, desc, status in activities:
        page.draw_rect(pymupdf.Rect(50, y, width - 50, y + 65), fill=(1.0, 1.0, 1.0), color=(0.7, 0.7, 0.7), width=0.8)
        page.insert_text((70, y + 38), time_range, fontname='korean', fontsize=16, color=(0.3, 0.3, 0.3))
        page.insert_text((220, y + 38), desc, fontname='korean', fontsize=16, color=(0.1, 0.1, 0.1))
        page.insert_text((740, y + 38), f"☑ {status}", fontname='korean', fontsize=16, color=(0.1, 0.5, 0.2))
        y += 65

    # Notes box
    y += 20
    page.draw_rect(pymupdf.Rect(50, y, width - 50, y + 140), fill=(0.97, 0.97, 0.97), color=(0.6, 0.6, 0.6), width=1)
    page.insert_text((70, y + 35), "특이사항 및 건강상태 메모:", fontname='korean', fontsize=16, color=(0.2, 0.2, 0.2))
    page.insert_text((70, y + 70), "- 체온 36.5℃ 정상, 간식 섭취 양호함.", fontname='korean', fontsize=15, color=(0.3, 0.3, 0.3))
    page.insert_text((70, y + 105), "- 귀가 인계 시 부모님께 금일 활동 내용 공유 및 구두 보고 완료.", fontname='korean', fontsize=15, color=(0.3, 0.3, 0.3))

    draw_watermark(page)
    save_doc(doc, filename)


def create_receipt(filename, store_name, date_str, items, total_amount, width=850, height=1250):
    doc = pymupdf.open()
    page = doc.new_page(width=width, height=height)
    page.insert_font(fontname='korean', fontfile=FONT_FILE)

    # Background
    page.draw_rect(pymupdf.Rect(0, 0, width, height), fill=(0.99, 0.99, 0.97))
    page.draw_rect(pymupdf.Rect(40, 40, width - 40, height - 40), color=(0.5, 0.5, 0.4), width=1.5)

    # Header
    page.insert_text((60, 95), "간이 영수증 · 활동비 지출 증빙(데모)", fontname='korean', fontsize=26, color=(0.2, 0.2, 0.2))
    page.draw_line(pymupdf.Point(60, 115), pymupdf.Point(width - 60, 115), color=(0.4, 0.4, 0.4), width=2)

    # Store info
    page.insert_text((60, 155), f"가맹점명: {store_name}", fontname='korean', fontsize=17, color=(0.2, 0.2, 0.2))
    page.insert_text((60, 185), f"거래일시: {date_str}", fontname='korean', fontsize=17, color=(0.2, 0.2, 0.2))
    page.insert_text((480, 155), "사업자번호: 000-00-00000(데모)", fontname='korean', fontsize=16, color=(0.4, 0.4, 0.4))
    page.insert_text((480, 185), "결제구분: 간편결제 / 카드", fontname='korean', fontsize=16, color=(0.4, 0.4, 0.4))

    # Items table
    y = 230
    page.draw_rect(pymupdf.Rect(60, y, width - 60, y + 35), fill=(0.92, 0.92, 0.90), color=(0.6, 0.6, 0.6), width=1)
    page.insert_text((80, y + 24), "품목명", fontname='korean', fontsize=16, color=(0.2, 0.2, 0.2))
    page.insert_text((420, y + 24), "수량", fontname='korean', fontsize=16, color=(0.2, 0.2, 0.2))
    page.insert_text((620, y + 24), "금액", fontname='korean', fontsize=16, color=(0.2, 0.2, 0.2))

    y += 35
    for name, qty, price in items:
        page.draw_line(pymupdf.Point(60, y + 45), pymupdf.Point(width - 60, y + 45), color=(0.8, 0.8, 0.8), width=0.8)
        page.insert_text((80, y + 30), name, fontname='korean', fontsize=16, color=(0.2, 0.2, 0.2))
        page.insert_text((430, y + 30), str(qty), fontname='korean', fontsize=16, color=(0.3, 0.3, 0.3))
        page.insert_text((600, y + 30), f"{price:,} 원", fontname='korean', fontsize=16, color=(0.1, 0.1, 0.1))
        y += 45

    # Total Box
    y += 30
    page.draw_rect(pymupdf.Rect(60, y, width - 60, y + 70), fill=(0.95, 0.96, 0.95), color=(0.2, 0.5, 0.3), width=2)
    page.insert_text((90, y + 45), "합계 금액 (Total)", fontname='korean', fontsize=20, color=(0.1, 0.4, 0.2))
    page.insert_text((550, y + 45), f"{total_amount:,} 원", fontname='korean', fontsize=24, color=(0.8, 0.1, 0.1))

    # Footer note
    y += 110
    page.insert_text((60, y), "* 본 증빙은 서비스 데모 시연을 위한 가상 영수증 견본입니다.", fontname='korean', fontsize=15, color=(0.4, 0.4, 0.4))
    page.insert_text((60, y + 25), "* 실제 과세 및 세무 효력이 없음을 확인합니다.", fontname='korean', fontsize=15, color=(0.4, 0.4, 0.4))

    draw_watermark(page)
    save_doc(doc, filename)


def create_illustration(filename, title, subtitle, width=1200, height=900):
    doc = pymupdf.open()
    page = doc.new_page(width=width, height=height)
    page.insert_font(fontname='korean', fontfile=FONT_FILE)

    # Pastel Background
    page.draw_rect(pymupdf.Rect(0, 0, width, height), fill=(0.97, 0.98, 1.0))

    # Header Bar
    page.draw_rect(pymupdf.Rect(40, 40, width - 40, 140), fill=(0.85, 0.92, 0.98), color=(0.4, 0.6, 0.8), width=1.5)
    page.insert_text((70, 95), title, fontname='korean', fontsize=30, color=(0.1, 0.3, 0.6))
    page.insert_text((70, 130), subtitle, fontname='korean', fontsize=18, color=(0.3, 0.4, 0.5))

    # Abstract Colorful Toy Blocks (No faces!)
    # House Shape
    house_rect = pymupdf.Rect(100, 260, 360, 520)
    page.draw_rect(house_rect, fill=(0.99, 0.91, 0.82), color=(0.85, 0.65, 0.4), width=2)
    # Roof triangle
    page.draw_polyline([pymupdf.Point(80, 260), pymupdf.Point(230, 170), pymupdf.Point(380, 260)], color=(0.8, 0.3, 0.3), fill=(0.95, 0.5, 0.4), closePath=True)
    page.insert_text((180, 390), "돌봄 놀이 공간", fontname='korean', fontsize=20, color=(0.4, 0.3, 0.2))

    # Stacking blocks
    colors = [(0.4, 0.7, 0.9), (0.9, 0.6, 0.8), (0.6, 0.85, 0.5), (0.95, 0.8, 0.3)]
    for i, c in enumerate(colors):
        b_rect = pymupdf.Rect(450, 450 - i * 75, 620, 520 - i * 75)
        page.draw_rect(b_rect, fill=c, color=(0.3, 0.3, 0.3), width=1.5)
    page.insert_text((475, 490), "블록 놀이", fontname='korean', fontsize=18, color=(0.1, 0.1, 0.1))

    # Books stack
    page.draw_rect(pymupdf.Rect(720, 320, 1080, 520), fill=(0.94, 0.94, 0.96), color=(0.5, 0.5, 0.6), width=1.5)
    page.insert_text((750, 370), "그림책 & 동화책 독서 코너", fontname='korean', fontsize=22, color=(0.2, 0.3, 0.5))
    page.insert_text((750, 415), "1. 유아 감정 발달 및 창의력 지도", fontname='korean', fontsize=17, color=(0.3, 0.3, 0.3))
    page.insert_text((750, 450), "2. 즐거운 한글 낱말 퀴즈 놀이", fontname='korean', fontsize=17, color=(0.3, 0.3, 0.3))
    page.insert_text((750, 485), "3. 안전 규칙 준수 및 정리정돈", fontname='korean', fontsize=17, color=(0.3, 0.3, 0.3))

    # Sunshine icon
    page.draw_circle(pymupdf.Point(1050, 100), 40, fill=(1.0, 0.88, 0.3), color=(0.9, 0.7, 0.1), width=2)

    draw_watermark(page)
    save_doc(doc, filename)


def save_doc(doc, filename):
    out_path = ASSETS_DIR / filename
    ext = out_path.suffix.lower()
    page = doc[0]
    if ext == '.pdf':
        doc.save(str(out_path))
    elif ext in ('.png', '.jpg', '.jpeg'):
        pix = page.get_pixmap(dpi=150)
        pix.save(str(out_path), output='png' if ext == '.png' else 'jpeg')
    doc.close()


def generate_all_images():
    ensure_dir()
    created = []

    # 1. Activity Logs (8 items: 5 PNG, 2 JPG, 1 PDF)
    activities_1 = [
        ("13:00~14:00", "아동 하교 인계 및 손씻기, 위생 지도", "완료"),
        ("14:00~15:30", "숙제 지도 및 창의 블록 놀이", "완료"),
        ("15:30~16:00", "영양 간식(과일, 우유) 섭취 지도", "완료"),
        ("16:00~17:30", "놀이터 야외 산책 및 안전 보행 교육", "완료"),
        ("17:30~18:00", "장난감 정리 및 부모님 인계 준비", "완료"),
    ]
    activities_2 = [
        ("09:00~10:30", "모닝 인사 및 건강상태(체온) 확인", "완료"),
        ("10:30~11:30", "동화책 읽기 및 종이접기 놀이", "완료"),
        ("11:30~12:30", "점심 식사 보조 및 식사 예절 지도", "완료"),
        ("12:30~14:00", "낮잠 시간 지도 및 실내 환기", "완료"),
        ("14:00~15:00", "실내 스트레칭 및 낱말 카드 게임", "완료"),
    ]
    logs = [
        ("activity_log_01.png", "돌봄 활동 확인표 - 주간 놀이지도(데모)", "2026-10-01", "김하늘(데모)", activities_1, 950, 1350),
        ("activity_log_02.png", "돌봄 활동 확인표 - 방과후 돌봄(데모)", "2026-10-02", "이지우(데모)", activities_2, 900, 1300),
        ("activity_log_03.png", "돌봄 활동 확인표 - 실내 놀이활동(데모)", "2026-10-05", "박민서(데모)", activities_1, 1000, 1400),
        ("activity_log_04.png", "돌봄 활동 확인표 - 종일 돌봄일지(데모)", "2026-10-06", "최서윤(데모)", activities_2, 920, 1320),
        ("activity_log_05.png", "돌봄 활동 확인표 - 영유아 케어기록(데모)", "2026-10-07", "정예준(데모)", activities_1, 980, 1380),
        ("activity_log_06.jpg", "돌봄 활동 확인표 - 주말 특별돌봄(데모)", "2026-10-08", "강도현(데모)", activities_2, 900, 1300),
        ("activity_log_07.jpg", "돌봄 활동 확인표 - 안전지도 일지(데모)", "2026-10-09", "윤서진(데모)", activities_1, 950, 1350),
        ("activity_log_08.pdf", "돌봄 활동 확인표 - 공식 확인서 서식(데모)", "2026-10-10", "임하은(데모)", activities_2, 850, 1200),
    ]
    for fn, t, d, c, act, w, h in logs:
        create_activity_log(fn, t, d, c, act, w, h)
        created.append(fn)

    # 2. Receipts (6 items: 3 PNG, 2 JPG, 1 PDF)
    receipts = [
        ("receipt_01.png", "행복문구 완구점(데모)", "2026-10-01 14:20", [("크레파스 24색", 1, 6500), ("스케치북 3권", 1, 4500)], 11000, 850, 1200),
        ("receipt_02.png", "초록마을 과일가게(데모)", "2026-10-03 15:10", [("유기농 사과 팩", 1, 7500), ("바나나 1송이", 1, 4000)], 11500, 880, 1250),
        ("receipt_03.png", "꿈나무 서점(데모)", "2026-10-05 16:30", [("그림책 1권", 1, 12000), ("스티커북", 1, 5000)], 17000, 850, 1200),
        ("receipt_04.jpg", "안전제일 약국(데모)", "2026-10-07 11:45", [("어린이 밴드", 2, 3000), ("소독용 티슈", 1, 3500)], 6500, 900, 1300),
        ("receipt_05.jpg", "키즈마트 편의점(데모)", "2026-10-08 17:15", [("어린이 주스", 3, 4500), ("유아 쌀과자", 2, 4000)], 8500, 860, 1220),
        ("receipt_06.pdf", "종합문구 유통(데모)", "2026-10-10 13:00", [("색종이 대용량", 1, 4000), ("안전가위", 2, 5000), ("풀 세트", 1, 3000)], 12000, 850, 1200),
    ]
    for fn, s, d, items, tot, w, h in receipts:
        create_receipt(fn, s, d, items, tot, w, h)
        created.append(fn)

    # 3. Illustrations (6 items: 3 PNG, 2 JPG, 1 PDF)
    illustrations = [
        ("illustration_01.png", "창의 놀이 및 신체 발달 계획도(데모)", "안전하고 즐거운 실내 활동 가이드", 1200, 900),
        ("illustration_02.png", "영유아 감성 독서 및 동화 지도 안내(데모)", "책 읽기를 통한 언어 발달 커리큘럼", 1300, 950),
        ("illustration_03.png", "블록 쌓기 및 집중력 향상 프로그램(데모)", "오감 자극 놀이 교육 안내", 1250, 920),
        ("illustration_04.jpg", "어린이 일과 시간표 및 생활 습관(데모)", "바른 식습관과 규칙적인 일과 안내", 1400, 1000),
        ("illustration_05.jpg", "실내외 안전사고 예방 점검 안내도(데모)", "돌봄 중 발생 가능한 위험 요소 예방", 1350, 980),
        ("illustration_06.pdf", "돌봄 교구 및 준비물 체크리스트 안내(데모)", "활동 전 사전 확인 교구 목록", 1200, 900),
    ]
    for fn, t, sub, w, h in illustrations:
        create_illustration(fn, t, sub, w, h)
        created.append(fn)

    return created


if __name__ == '__main__':
    images = generate_all_images()
    print(f"Generated {len(images)} demo assets in {ASSETS_DIR}")
    for img in images:
        path = ASSETS_DIR / img
        print(f"  {img} ({path.stat().st_size:,} bytes)")
