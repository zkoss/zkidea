package org.zkoss.zkpreview;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ColorScheme;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue #74: a light IDE showed the preview with a dark scrollbar. The report came from Windows,
 * where the embedded Chromium follows the OS dark mode. Draws the preview canvas in a real Chromium
 * with dark mode forced and reads the scrollbar's pixels. Windows only: macOS uses overlay
 * scrollbars, which a screenshot does not show.
 */
@EnabledOnOs(OS.WINDOWS)
class CanvasScrollbarColorTest {

    private static final int WIDTH = 400;
    private static final int HEIGHT = 200;
    private static final String PAGE =
            "<html><head></head><body><div style=\"width:3000px;height:40px\">wide</div></body></html>";
    /** The canvas rule before #74, as the control. */
    private static final String PRE_74_PAGE = PAGE.replace("<head>",
            "<head><style>html{background:#fff}</style>");
    private static final int DARK_BELOW = 128;

    @Test
    void preFixCanvasGetsADarkScrollbarInDarkMode() throws IOException {
        int brightness = scrollbarTrackBrightness(PRE_74_PAGE);
        assertTrue(brightness < DARK_BELOW,
                "control did not reproduce #74: the scrollbar track is light (" + brightness + ")");
    }

    @Test
    void previewCanvasKeepsTheScrollbarLightInDarkMode() throws IOException {
        int brightness = scrollbarTrackBrightness(PreviewHttpServer.withCanvasBackground(PAGE));
        assertTrue(brightness >= DARK_BELOW, "the scrollbar track is dark (" + brightness + ")");
    }

    /** Mean RGB of a pixel in the horizontal scrollbar's track, right of the thumb. */
    private static int scrollbarTrackBrightness(String html) throws IOException {
        BrowserType.LaunchOptions launch = new BrowserType.LaunchOptions()
                .setHeadless(true)
                .setArgs(List.of("--force-dark-mode"))
                // Playwright hides scrollbars in headless mode by default; the test is about them.
                .setIgnoreDefaultArgs(List.of("--hide-scrollbars"));
        try (Playwright playwright = Playwright.create();
             Browser browser = playwright.chromium().launch(launch)) {
            BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                    .setViewportSize(WIDTH, HEIGHT)
                    .setColorScheme(ColorScheme.DARK));
            Page page = context.newPage();
            page.setContent(html);
            BufferedImage shot = ImageIO.read(new ByteArrayInputStream(page.screenshot()));
            int rgb = shot.getRGB(WIDTH * 3 / 4, shot.getHeight() - 8);
            int brightness = (((rgb >> 16) & 0xff) + ((rgb >> 8) & 0xff) + (rgb & 0xff)) / 3;
            System.out.println("scrollbar track rgb=" + Integer.toHexString(rgb & 0xffffff)
                    + " brightness=" + brightness);
            return brightness;
        }
    }
}
