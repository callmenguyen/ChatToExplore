"""Short info for rulers comes from the Wikipedia lead; Han-script parentheticals are dropped first."""
from crawler.pipeline import ruler_short_info


def test_drops_nested_han_parenthetical_and_cuts_at_sentence():
    lead = ("Trần Thánh Tông (chữ Hán: 陳聖宗, tên thật là Trần Hoảng (陳晃), 12 tháng 10 năm 1240 – 3 tháng 7 năm 1290) "
            "là vị hoàng đế thứ hai của nhà Trần. Ông trị vì từ năm 1258 đến năm 1278 và cùng cha lãnh đạo kháng chiến "
            "chống quân Nguyên Mông lần thứ nhất, sau đó làm Thái thượng hoàng trong nhiều năm.")
    assert ruler_short_info(lead) == "Trần Thánh Tông là vị hoàng đế thứ hai của nhà Trần."


def test_keeps_plain_parentheticals():
    lead = "Lê Lợi (1385 – 1433) là vị hoàng đế sáng lập nhà Hậu Lê."
    assert ruler_short_info(lead) == lead


def test_drops_chu_nom_parenthetical_without_cjk():
    assert ruler_short_info("Quang Trung (chữ Nôm: xem bài) là hoàng đế nhà Tây Sơn.") == "Quang Trung là hoàng đế nhà Tây Sơn."


def test_none_and_blank():
    assert ruler_short_info(None) is None
    assert ruler_short_info("   ") is None


def test_unbalanced_parenthesis_is_left_alone():
    assert ruler_short_info("Vua A (chữ Hán: 王 là vua.") == "Vua A (chữ Hán: 王 là vua."
