#!/usr/bin/env python3
"""Allow 25% native world resolution without changing defaults or output HUD size."""
from pathlib import Path
import sys

root = Path(sys.argv[1])
base = 'crates/horizon-client-render/src/'

def change(path, pairs):
    p = root / path
    s = p.read_text()
    for old, new in pairs:
        count = s.count(old)
        assert count == 1, f'{p}: expected one anchor (got {count}): {old[:90]!r}'
        s = s.replace(old, new, 1)
    p.write_text(s)

change(base + 'graphics.rs', [
    ('World resolution as a percentage of the window\'s (50..=200).',
     'World resolution as a percentage of the window\'s (25..=200 per axis).'),
    ('"resolutionScale" => g.resolution_scale = number(g.resolution_scale).clamp(50, 200),',
     '"resolutionScale" => g.resolution_scale = number(g.resolution_scale).clamp(25, 200),'),
    ('    #[test]\n    fn round_trips() {', '''    #[test]
    fn resolution_scale_saved_range_includes_quarter_resolution() {
        // Include the browser profile migration marker so this exercises the saved setting
        // rather than the old-profile migration, on every target.
        for (requested, expected) in [(0, 25), (24, 25), (25, 25), (30, 30), (50, 50),
                                      (100, 100), (200, 200), (201, 200)] {
            let g = Graphics::parse(&format!(
                "resolutionScale:{requested}\\ncardSmpDynamicResolution:1\\n"
            ));
            assert_eq!(g.resolution_scale, expected);
            assert_eq!(Graphics::parse(&g.serialize()).resolution_scale, expected);
        }
    }

    #[test]
    fn round_trips() {'''),
])

change(base + 'graphics_ui.rs', [
    ('H::ResolutionScale => Some((g.resolution_scale as f32 - 50.0) / 150.0),',
     'H::ResolutionScale => Some((g.resolution_scale as f32 - 25.0) / 175.0),'),
    ('H::ResolutionScale => Some(30),', 'H::ResolutionScale => Some(35),'),
    ('H::ResolutionScale => g.resolution_scale = (50.0 + (v * 30.0).round() * 5.0) as u32,',
     'H::ResolutionScale => g.resolution_scale = (25.0 + (v.clamp(0.0, 1.0) * 35.0).round() * 5.0) as u32,'),
    ('    #[test]\n    fn graphics_step_slider_matches_set_slider_for_all_options() {', '''    #[test]
    fn resolution_slider_round_trips_every_five_percent_from_25_to_200() {
        let h = H::ResolutionScale;
        let mut s = Settings::default();
        assert_eq!(h.slider_steps(), Some(35));
        for i in 0..=35 {
            let pos = i as f32 / 35.0;
            h.set_slider(&mut s, pos);
            assert_eq!(s.horizon.resolution_scale, 25 + i * 5);
            assert!((h.slider(&s).unwrap() - pos).abs() < 1e-6);
        }
        h.set_slider(&mut s, -0.5);
        assert_eq!(s.horizon.resolution_scale, 25);
        h.set_slider(&mut s, 1.5);
        assert_eq!(s.horizon.resolution_scale, 200);
    }

    #[test]
    fn graphics_step_slider_matches_set_slider_for_all_options() {'''),
])

change(base + 'dynamic_resolution.rs', [
    ('    #[test]\n    fn a_slow_scene_still_steps_down() {', '''    #[test]
    fn dynamic_floor_can_be_quarter_resolution_for_both_paces() {
        for pace in [Pace::Quick, Pace::Gentle] {
            let mut d = DynamicResolution::new();
            assert_eq!(d.scale(25), 25);
            // 6ms permits even a 25 -> 35% step: 6 * (35/25)^2 < 15.8ms.
            run(&mut d, 150_000.0, 6.0, 8.0, 25, pace);
            assert_eq!(d.scale(25), 100);
            run(&mut d, 150_000.0, 40.0, 40.0, 25, pace);
            assert_eq!(d.scale(25), 25);
            assert_eq!(run(&mut d, 30_000.0, 40.0, 40.0, 25, pace), None);
            // Changing the selected floor cannot leave a scale below it.
            assert_eq!(d.scale(45), 45);
            d.reset();
            assert_eq!(d.scale(25), 25);
        }
    }

    #[test]
    fn timestamp_less_frames_step_down_to_quarter_resolution_without_overshoot() {
        let mut d = DynamicResolution::new();
        run(&mut d, 150_000.0, 6.0, 8.0, 25, Pace::Quick);
        assert_eq!(d.scale(25), 100);
        let mut elapsed = 0.0;
        while elapsed < 150_000.0 {
            d.observe(None, 40.0, 25, 60, Pace::Quick);
            assert!((25..=100).contains(&d.scale(25)));
            elapsed += 40.0;
        }
        assert_eq!(d.scale(25), 25);
    }

    #[test]
    fn a_slow_scene_still_steps_down() {'''),
])

change(base + 'gfx/world_post.rs', [
    ('World resolution relative to the window (0.5..=2.0).',
     'World resolution relative to the window (0.25..=2.0).'),
    ('    #[test]\n    fn a_pack_draws_at_the_scaled_window_without_taa_s_upscaling() {', '''    #[test]
    fn quarter_resolution_is_one_sixteenth_the_window_pixels() {
        let window = [2560, 1440];
        let (world, output) = sizes(window, 0.25, 1.0);
        assert_eq!(world, [640, 360]);
        assert_eq!(output, world);
        assert_eq!(world[0] * world[1] * 16, window[0] * window[1]);
        // Odd sizes round to the nearest pixel; tiny surfaces stay valid.
        assert_eq!(sizes([1281, 721], 0.25, 1.0).0, [320, 180]);
        assert_eq!(sizes([1, 1], 0.25, 4.0), ([1, 1], [1, 1]));
    }

    #[test]
    fn a_pack_draws_at_the_scaled_window_without_taa_s_upscaling() {'''),
    ('            ([1281, 721], 0.5, 2.0, [321, 181], [641, 361]),',
     '            ([1281, 721], 0.5, 2.0, [321, 181], [641, 361]),\n            ([2560, 1440], 0.25, 2.0, [320, 180], [640, 360]),'),
])

# The render-target path already supports 0.25; guard its clamp and OOM fallback.
assert 'self.world_post.scale = scale.clamp(0.25, 2.0);' in (root / (base + 'gfx.rs')).read_text()
assert 'const MIN_SCALE: f32 = 0.25;' in (root / (base + 'gfx/world_post.rs')).read_text()

change('docs/graphics.md', [
    ('Dynamic Resolution (`dynamicResolution`, off by default,',
     'Resolution Scale ranges from 25% to 200% in 5-point slider steps, per axis. At 25%, the world target has about one sixteenth the window pixels when TAA upscaling is off. The HUD and menus remain at window resolution.\n\nDynamic Resolution (`dynamicResolution`, off by default,'),
])
print('Enabled selectable 25–200% world resolution; kept renderer, defaults and HUD unchanged.')
