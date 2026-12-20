//! Векторные контурные иконки TaskTrek в стиле Flaticon/Lucide (outline, 1.6px stroke).
//! Рисуем через egui::Painter — без внешних PNG/SVG и лицензионных ассетов: один код,
//! резкие на любом DPI, единая толщина и цвет = аккуратные кнопки вместо юникод-глифов.

use eframe::egui::{pos2, vec2, Color32, Painter, Pos2, Rect, Rounding, Stroke, Ui, Vec2};

#[derive(Clone, Copy)]
pub enum Icon {
    Plus, Sync, Sun, Moon, Search, Today, All, Folder, Projects, Check, Bell, Clock, Wifi, Dot, Priority,
    Trash, Qr, NewProject,
}

impl Icon {
    pub fn paint(self, painter: &Painter, rect: Rect, color: Color32, w: f32) {
        let s = Stroke::new(w, color);
        let c = rect.center();
        let r = rect.width().min(rect.height()) * 0.5;
        match self {
            Icon::Plus => {
                painter.line_segment([pos2(c.x - r * 0.6, c.y), pos2(c.x + r * 0.6, c.y)], s);
                painter.line_segment([pos2(c.x, c.y - r * 0.6), pos2(c.x, c.y + r * 0.6)], s);
            }
            Icon::Sync => {
                painter.circle_stroke(c, r * 0.72, s);
                painter.line_segment([pos2(c.x + r * 0.52, c.y - r * 0.5), pos2(c.x + r * 0.78, c.y - r * 0.16)], s);
                painter.line_segment([pos2(c.x + r * 0.78, c.y - r * 0.16), pos2(c.x + r * 0.36, c.y - r * 0.24)], s);
            }
            Icon::Sun => {
                painter.circle_stroke(c, r * 0.4, s);
                for i in 0..8 {
                    let a = i as f32 * std::f32::consts::FRAC_PI_4;
                    let (sa, co) = a.sin_cos();
                    painter.line_segment([pos2(c.x + co * r * 0.6, c.y + sa * r * 0.6), pos2(c.x + co * r * 0.85, c.y + sa * r * 0.85)], s);
                }
            }
            Icon::Moon => {
                painter.circle_stroke(c, r * 0.7, s);
                painter.circle_filled(pos2(c.x + r * 0.34, c.y - r * 0.26), r * 0.46, color);
            }
            Icon::Search => {
                painter.circle_stroke(pos2(c.x - r * 0.12, c.y - r * 0.12), r * 0.5, s);
                painter.line_segment([pos2(c.x + r * 0.25, c.y + r * 0.25), pos2(c.x + r * 0.72, c.y + r * 0.72)], s);
            }
            Icon::Today => {
                painter.rect_stroke(Rect::from_min_size(pos2(c.x - r * 0.7, c.y - r * 0.6), vec2(r * 1.4, r * 1.3)), Rounding::same(2.0), s);
                painter.line_segment([pos2(c.x - r * 0.7, c.y - r * 0.28), pos2(c.x + r * 0.7, c.y - r * 0.28)], s);
                painter.line_segment([pos2(c.x - r * 0.34, c.y - r * 0.86), pos2(c.x - r * 0.34, c.y - r * 0.42)], s);
                painter.line_segment([pos2(c.x + r * 0.34, c.y - r * 0.86), pos2(c.x + r * 0.34, c.y - r * 0.42)], s);
            }
            Icon::All => {
                for i in -1..=1 {
                    let y = c.y + i as f32 * r * 0.46;
                    painter.line_segment([pos2(c.x - r * 0.62, y), pos2(c.x + r * 0.62, y)], s);
                }
            }
            Icon::Folder => {
                painter.line_segment([pos2(c.x - r * 0.75, c.y - r * 0.45), pos2(c.x - r * 0.15, c.y - r * 0.45)], s);
                painter.line_segment([pos2(c.x - r * 0.15, c.y - r * 0.45), pos2(c.x, c.y - r * 0.2)], s);
                painter.line_segment([pos2(c.x, c.y - r * 0.2), pos2(c.x + r * 0.75, c.y - r * 0.2)], s);
                painter.rect_stroke(Rect::from_min_size(pos2(c.x - r * 0.75, c.y - r * 0.2), vec2(r * 1.5, r * 0.95)), Rounding::same(2.0), s);
            }
            Icon::Projects => {
                painter.rect_stroke(Rect::from_min_size(pos2(c.x - r * 0.7, c.y - r * 0.7), vec2(r * 1.4, r * 1.4)), Rounding::same(2.0), s);
                painter.line_segment([pos2(c.x - r * 0.7, c.y - r * 0.22), pos2(c.x + r * 0.7, c.y - r * 0.22)], s);
                painter.line_segment([pos2(c.x - r * 0.18, c.y - r * 0.22), pos2(c.x - r * 0.18, c.y + r * 0.7)], s);
            }
            Icon::Check => {
                painter.line_segment([pos2(c.x - r * 0.55, c.y), pos2(c.x - r * 0.1, c.y + r * 0.45)], s);
                painter.line_segment([pos2(c.x - r * 0.1, c.y + r * 0.45), pos2(c.x + r * 0.6, c.y - r * 0.5)], s);
            }
            Icon::Bell => {
                painter.line_segment([pos2(c.x - r * 0.5, c.y + r * 0.45), pos2(c.x + r * 0.5, c.y + r * 0.45)], s);
                painter.line_segment([pos2(c.x - r * 0.5, c.y + r * 0.45), pos2(c.x - r * 0.35, c.y - r * 0.1)], s);
                painter.line_segment([pos2(c.x - r * 0.35, c.y - r * 0.1), pos2(c.x - r * 0.2, c.y - r * 0.55)], s);
                painter.line_segment([pos2(c.x - r * 0.2, c.y - r * 0.55), pos2(c.x + r * 0.2, c.y - r * 0.55)], s);
                painter.line_segment([pos2(c.x + r * 0.2, c.y - r * 0.55), pos2(c.x + r * 0.35, c.y - r * 0.1)], s);
                painter.line_segment([pos2(c.x + r * 0.35, c.y - r * 0.1), pos2(c.x + r * 0.5, c.y + r * 0.45)], s);
                painter.circle_filled(pos2(c.x, c.y + r * 0.65), r * 0.12, color);
            }
            Icon::Clock => {
                painter.circle_stroke(c, r * 0.72, s);
                painter.line_segment([c, pos2(c.x, c.y - r * 0.44)], s);
                painter.line_segment([c, pos2(c.x + r * 0.34, c.y + r * 0.2)], s);
            }
            Icon::Wifi => {
                for i in 0..3 {
                    let rr = r * (0.28 + 0.22 * i as f32);
                    painter.line_segment([pos2(c.x - rr * 0.7, c.y + rr * 0.35), pos2(c.x, c.y - rr * 0.6)], s);
                    painter.line_segment([pos2(c.x, c.y - rr * 0.6), pos2(c.x + rr * 0.7, c.y + rr * 0.35)], s);
                }
                painter.circle_filled(pos2(c.x, c.y + r * 0.65), r * 0.09, color);
            }
            Icon::Dot => { painter.circle_filled(c, r * 0.42, color); }
            Icon::Priority => { painter.circle_filled(c, r * 0.55, color); }
            Icon::Trash => {
                painter.rect_stroke(Rect::from_min_size(pos2(c.x - r * 0.45, c.y - r * 0.35), vec2(r * 0.9, r * 1.05)), Rounding::same(1.0), s);
                painter.line_segment([pos2(c.x - r * 0.62, c.y - r * 0.35), pos2(c.x + r * 0.62, c.y - r * 0.35)], s);
                painter.line_segment([pos2(c.x - r * 0.2, c.y - r * 0.62), pos2(c.x + r * 0.2, c.y - r * 0.62)], s);
                painter.line_segment([pos2(c.x - r * 0.18, c.y - r * 0.05), pos2(c.x - r * 0.18, c.y + r * 0.5)], s);
                painter.line_segment([pos2(c.x + r * 0.18, c.y - r * 0.05), pos2(c.x + r * 0.18, c.y + r * 0.5)], s);
            }
            Icon::Qr => {
                let q = r * 0.36;
                for (ox, oy) in [(-0.72, -0.72), (0.72, -0.72), (-0.72, 0.72)] {
                    painter.rect_stroke(Rect::from_min_size(pos2(c.x + ox as f32 * r - q * 0.5, c.y + oy as f32 * r - q * 0.5), vec2(q, q)), Rounding::same(1.0), s);
                    painter.circle_filled(pos2(c.x + ox as f32 * r, c.y + oy as f32 * r), q * 0.22, color);
                }
                painter.rect_filled(Rect::from_min_size(pos2(c.x + r * 0.32, c.y + r * 0.32), vec2(q * 0.5, q * 0.5)), Rounding::same(1.0), color);
                painter.rect_filled(Rect::from_min_size(pos2(c.x + r * 0.62, c.y + r * 0.02), vec2(q * 0.3, q * 0.3)), Rounding::same(1.0), color);
            }
            Icon::NewProject => {
                painter.rect_stroke(Rect::from_min_size(pos2(c.x - r * 0.75, c.y - r * 0.5), vec2(r * 1.5, r * 1.05)), Rounding::same(2.0), s);
                painter.line_segment([pos2(c.x - r * 0.75, c.y - r * 0.18), pos2(c.x + r * 0.75, c.y - r * 0.18)], s);
                painter.line_segment([pos2(c.x, c.y - r * 0.15), pos2(c.x, c.y + r * 0.45)], s);
                painter.line_segment([pos2(c.x - r * 0.3, c.y + r * 0.15), pos2(c.x + r * 0.3, c.y + r * 0.15)], s);
            }
        }
    }
}

/// Квадратная икон-кнопка 34×34 с единым fill/hover/radius — без кривых юникод-глифов.
pub fn icon_button(ui: &mut Ui, icon: Icon, theme: &crate::Theme, accent: bool) -> bool {
    let resp = ui.add_sized(
        [34.0, 34.0],
        egui::Button::new("")
            .fill(if accent { theme.accent } else { theme.bg_raised })
            .stroke(Stroke::new(1.0, if accent { theme.accent } else { theme.border }))
            .rounding(Rounding::same(8.0)),
    );
    let col = if accent { Color32::BLACK } else { theme.text };
    icon.paint(ui.painter(), resp.rect.shrink(9.0), col, 1.6);
    resp.clicked()
}

/// Кнопка «иконка + текст» одним хит-боксом, фиксированная высота 34/36, radius 8/10, hover.
pub fn labeled_button(ui: &mut Ui, icon: Icon, label: &str, primary: bool, theme: &crate::Theme) -> bool {
    let w = 32.0 + label.chars().count() as f32 * 7.2;
    let resp = ui.add_sized(
        [w, 34.0],
        egui::Button::new("")
            .fill(if primary { theme.accent } else { theme.bg_raised })
            .stroke(Stroke::new(1.0, if primary { theme.accent } else { theme.border }))
            .rounding(Rounding::same(8.0)),
    );
    let col = if primary { Color32::BLACK } else { theme.text };
    let ir = Rect::from_min_size(resp.rect.min + vec2(9.0, 9.0), Vec2::splat(16.0));
    icon.paint(ui.painter(), ir, col, 1.6);
    let tp = resp.rect.min + vec2(31.0, 10.0);
    ui.painter().text(tp, egui::Align2::LEFT_TOP, label, egui::FontId::proportional(12.0), col);
    resp.clicked()
}
