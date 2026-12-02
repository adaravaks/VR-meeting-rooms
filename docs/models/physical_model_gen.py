# Запуск: python3 docs/models/physical_model_gen.py && dot -Tpng docs/models/physical_model.dot -o docs/diagrams/physical_model.png
# Физическая модель данных (SQLite) в формате Graphviz: таблицы со столбцами, типами и ключами
T = {
 "app_user": ("Пользователь", [("PK","id","INTEGER",""),("","full_name","TEXT","NOT NULL"),("UK","email","TEXT","")]),
 "meeting": ("Совещание", [("PK","id","INTEGER",""),("","topic","TEXT","NOT NULL"),("","meeting_date","TEXT","ГГГГ-ММ-ДД"),
     ("","planned_start","TEXT","ЧЧ:ММ"),("","planned_end","TEXT","> planned_start"),("","actual_start","TEXT",""),
     ("","actual_end","TEXT",""),("UK","invite_code","TEXT",""),("","status","TEXT","PLANNED / LIVE / ENDED")]),
 "seat": ("Место (справочник)", [("PK","number","INTEGER","0–7"),("","side","TEXT","HEAD / LEFT / RIGHT"),
     ("","row_from_screen","INTEGER",""),("","organizer_only","INTEGER","0 / 1")]),
 "participation": ("Участие", [("PK","id","INTEGER",""),("FK","meeting_id","INTEGER","UK (meeting_id, user_id)"),
     ("FK","user_id","INTEGER","индекс"),("","role","TEXT","1 организатор, ≤ 1 секретаря")]),
 "agenda_item": ("Пункт повестки", [("PK","id","INTEGER",""),("FK","meeting_id","INTEGER",""),
     ("","item_no","INTEGER","UK (meeting_id, item_no)"),("","position","INTEGER","UK (meeting_id, position)"),
     ("","title","TEXT","NOT NULL"),("FK","speaker_id","INTEGER","")]),
 "protocol": ("Протокол", [("PK","id","INTEGER",""),("FK","meeting_id","INTEGER","UK"),("","created_at","TEXT","NOT NULL"),
     ("","status","TEXT","DRAFT / APPROVED"),("FK","approved_by_id","INTEGER","только у APPROVED"),
     ("","approved_at","TEXT","только у APPROVED")]),
 "connection_session": ("Сеанс подключения", [("PK","id","INTEGER",""),("FK","participation_id","INTEGER","индекс"),
     ("","joined_at","TEXT","NOT NULL"),("","left_at","TEXT","≥ joined_at")]),
 "speak_request": ("Заявка на выступление", [("PK","id","INTEGER",""),("FK","participation_id","INTEGER","индекс"),
     ("","raised_at","TEXT","NOT NULL"),("","closed_at","TEXT","NULL только у WAITING"),("","outcome","TEXT","4 исхода"),
     ("FK","granted_by_id","INTEGER","только у FLOOR_GIVEN")]),
 "decision": ("Решение", [("PK","id","INTEGER",""),("FK","agenda_item_id","INTEGER","индекс"),("","text","TEXT","NOT NULL"),
     ("FK","responsible_id","INTEGER","NOT NULL, индекс"),("","deadline","TEXT","ГГГГ-ММ-ДД"),
     ("","recorded_at","TEXT","NOT NULL"),("FK","recorded_by_id","INTEGER","NOT NULL")]),
 "seat_occupation": ("Занятие места", [("PK","id","INTEGER",""),("FK","session_id","INTEGER","индекс"),
     ("FK","seat_number","INTEGER",""),("","started_at","TEXT","NOT NULL"),("","ended_at","TEXT","≥ started_at"),
     ("","reason","TEXT","способ назначения")]),
}
# (родитель, столбец родителя, потомок, столбец потомка, обязательна ли связь для потомка, минимум детей 1)
E = [("app_user","id","participation","user_id",True,False),("meeting","id","participation","meeting_id",True,True),
     ("meeting","id","agenda_item","meeting_id",True,False),("meeting","id","protocol","meeting_id",True,None),
     ("participation","id","agenda_item","speaker_id",False,False),("participation","id","protocol","approved_by_id",False,False),
     ("participation","id","connection_session","participation_id",True,False),
     ("participation","id","speak_request","participation_id",True,False),("participation","id","speak_request","granted_by_id",False,False),
     ("agenda_item","id","decision","agenda_item_id",True,False),("participation","id","decision","responsible_id",True,False),
     ("participation","id","decision","recorded_by_id",True,False),
     ("connection_session","id","seat_occupation","session_id",True,True),("seat","number","seat_occupation","seat_number",True,False)]
RANKS = [["app_user","meeting"],["participation","agenda_item","protocol"],["connection_session","speak_request","decision"],["seat_occupation","seat"]]
def esc(s): return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
out = ['digraph G {', ' graph [rankdir=TB, splines=spline, nodesep=0.45, ranksep=0.7, forcelabels=true, fontname="Liberation Sans", dpi=200, pad=0.1];',
       ' node [shape=plain, fontname="Liberation Sans", fontsize=10];', ' edge [color="#555555", penwidth=1.0, dir=both, fontname="Liberation Sans"];']
for name,(ru,cols) in T.items():
    rows = ['<TR><TD COLSPAN="3" BGCOLOR="#dfe6f3"><B>%s</B><BR/><FONT POINT-SIZE="9">%s</FONT></TD></TR>' % (name, esc(ru))]
    for k,c,t,note in cols:
        kk = '<B>%s</B>' % k if k else ' '
        rows.append('<TR><TD ALIGN="LEFT">%s</TD><TD ALIGN="LEFT">%s</TD><TD ALIGN="LEFT">%s</TD></TR>' % (kk, c, t))
    out.append(' %s [label=<<TABLE BORDER="0" CELLBORDER="1" CELLSPACING="0" CELLPADDING="3">%s</TABLE>>];' % (name, "".join(rows)))
for r in RANKS:
    out.append(' { rank=same; %s }' % "; ".join(r))
for p,pc,c,cc,mand,minone in E:
    tail = "teetee" if mand else "teeodot"
    head = "teeodot" if minone is None else ("crowtee" if minone else "crowodot")
    many = sum(1 for e in E if e[0] == p and e[2] == c) > 1   # подпись, только если связей между таблицами несколько
    lab = ', xlabel=<<FONT POINT-SIZE="8" COLOR="#333333">%s</FONT>>' % cc if many else ''
    out.append(' %s -> %s [arrowtail=%s, arrowhead=%s%s];' % (p, c, tail, head, lab))
out.append('}')
open(__file__.replace('_gen.py', '.dot'), 'w', encoding='utf-8').write("\n".join(out))
