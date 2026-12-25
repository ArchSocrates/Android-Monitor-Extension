package app.voyager;

import java.util.ArrayDeque;

/**
 * Finds the background of a photo, offline, so a sticker can be cut out of it. It learns the
 * background's colours from the photo's edges, spreads in from the edges across pixels of those
 * colours until it meets the subject's outline, then tidies the result: specks go, holes of
 * background colour inside the subject are opened, and the edge is softened. It works best on a
 * subject against a plain or clearly different background; the brushes fix the rest.
 */
final class Cutout {
    private Cutout() { }

    /** The result: how opaque each pixel is (0 to 255), and whether the subject was clear. */
    static final class Result {
        final byte[] alpha;
        final boolean confident;
        Result(byte[] alpha, boolean confident) {
            this.alpha = alpha;
            this.confident = confident;
        }
    }

    /** The background of an image of w by h ARGB pixels. */
    static Result find(int[] argb, int w, int h) {
        int n = w * h;
        float[] lab = new float[n * 3];
        for (int i = 0; i < n; i++) toLab(argb[i], lab, i * 3);

        // 1. The background's colours: clusters of the pixels around the edge.
        int ring = Math.max(2, Math.min(w, h) / 40);
        int count = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (x < ring || y < ring || x >= w - ring || y >= h - ring) count++;
        float[] edge = new float[count * 3];
        int k = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            if (x < ring || y < ring || x >= w - ring || y >= h - ring) {
                int i = (y * w + x) * 3;
                edge[k++] = lab[i];
                edge[k++] = lab[i + 1];
                edge[k++] = lab[i + 2];
            }
        }
        float[][] centres = clusters(edge, count, 5);

        // How far each pixel's colour is from the background's nearest colour.
        float[] far = new float[n];
        for (int i = 0; i < n; i++) far[i] = nearest(lab, i * 3, centres);
        // The threshold follows how much the edge itself varies.
        float spread = 0;
        for (int i = 0; i < count; i++) spread += nearest(edge, i * 3, centres);
        spread /= Math.max(1, count);
        float limit = Math.max(9f, Math.min(28f, spread * 3.2f + 6f));

        // 2. Spread in from the edges over background-coloured pixels, stopping at sharp edges.
        byte[] bg = new byte[n];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int x = 0; x < w; x++) {
            seed(bg, queue, far, x, limit);
            seed(bg, queue, far, (h - 1) * w + x, limit);
        }
        for (int y = 0; y < h; y++) {
            seed(bg, queue, far, y * w, limit);
            seed(bg, queue, far, y * w + w - 1, limit);
        }
        int[] dx = {1, -1, 0, 0}, dy = {0, 0, 1, -1};
        while (!queue.isEmpty()) {
            int i = queue.poll();
            int x = i % w, y = i / w;
            for (int d = 0; d < 4; d++) {
                int nx = x + dx[d], ny = y + dy[d];
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                int j = ny * w + nx;
                if (bg[j] != 0 || far[j] > limit) continue;
                // A big jump in colour from a neighbour is the subject's outline.
                if (step(lab, i * 3, j * 3) > limit * 1.4f) continue;
                bg[j] = 1;
                queue.add(j);
            }
        }

        // 3. Holes: enclosed patches of plainly background colour, such as between an arm and a side.
        byte[] seen = new byte[n];
        int[] stack = new int[n], members = new int[n];
        for (int s = 0; s < n; s++) {
            if (bg[s] != 0 || seen[s] != 0 || far[s] > limit * 0.55f) continue;
            int top = 0, size = 0;
            stack[top++] = s;
            seen[s] = 1;
            while (top > 0) {
                int i = stack[--top];
                members[size++] = i;
                int x = i % w, y = i / w;
                for (int d = 0; d < 4; d++) {
                    int nx = x + dx[d], ny = y + dy[d];
                    if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                    int j = ny * w + nx;
                    if (seen[j] != 0 || bg[j] != 0 || far[j] > limit * 0.55f) continue;
                    seen[j] = 1;
                    stack[top++] = j;
                }
            }
            // Only clear patches big enough to be gaps, not small details in the subject.
            if (size > n / 200) for (int m = 0; m < size; m++) bg[members[m]] = 1;
        }

        // 4. Specks: keep the subject's large parts only.
        int[] label = new int[n];
        int labels = 0, biggest = 0;
        java.util.ArrayList<Integer> sizes = new java.util.ArrayList<>();
        sizes.add(0);
        for (int s = 0; s < n; s++) {
            if (bg[s] != 0 || label[s] != 0) continue;
            labels++;
            int top = 0, size = 0;
            stack[top++] = s;
            label[s] = labels;
            while (top > 0) {
                int i = stack[--top];
                size++;
                int x = i % w, y = i / w;
                for (int d = 0; d < 4; d++) {
                    int nx = x + dx[d], ny = y + dy[d];
                    if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                    int j = ny * w + nx;
                    if (bg[j] != 0 || label[j] != 0) continue;
                    label[j] = labels;
                    stack[top++] = j;
                }
            }
            sizes.add(size);
            biggest = Math.max(biggest, size);
        }
        int kept = 0;
        for (int i = 0; i < n; i++) {
            if (bg[i] == 0 && sizes.get(label[i]) < Math.max(4, biggest / 40)) bg[i] = 1;
            if (bg[i] == 0) kept++;
        }

        // 5. A soft edge: a light blur of the mask.
        byte[] alpha = new byte[n];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int sum = 0, cnt = 0;
            for (int yy = Math.max(0, y - 1); yy <= Math.min(h - 1, y + 1); yy++)
                for (int xx = Math.max(0, x - 1); xx <= Math.min(w - 1, x + 1); xx++) {
                    sum += bg[yy * w + xx] == 0 ? 255 : 0;
                    cnt++;
                }
            alpha[y * w + x] = (byte) (sum / cnt);
        }
        float share = kept / (float) n;
        return new Result(alpha, share > 0.02f && share < 0.92f && labels > 0);
    }

    private static void seed(byte[] bg, ArrayDeque<Integer> q, float[] far, int i, float limit) {
        if (bg[i] != 0 || far[i] > limit) return;
        bg[i] = 1;
        q.add(i);
    }

    private static float step(float[] lab, int a, int b) {
        float dl = lab[a] - lab[b], da = lab[a + 1] - lab[b + 1], db = lab[a + 2] - lab[b + 2];
        return (float) Math.sqrt(dl * dl + da * da + db * db);
    }

    private static float nearest(float[] lab, int i, float[][] centres) {
        float best = Float.MAX_VALUE;
        for (float[] c : centres) {
            float dl = lab[i] - c[0], da = lab[i + 1] - c[1], db = lab[i + 2] - c[2];
            best = Math.min(best, dl * dl + da * da + db * db);
        }
        return (float) Math.sqrt(best);
    }

    /** A few k-means clusters of colours; clusters with almost no members are dropped. */
    private static float[][] clusters(float[] pts, int count, int k) {
        k = Math.max(1, Math.min(k, count));
        float[][] c = new float[k][3];
        for (int j = 0; j < k; j++) {
            int i = (int) ((long) j * count / k) * 3;
            c[j][0] = pts[i];
            c[j][1] = pts[i + 1];
            c[j][2] = pts[i + 2];
        }
        int[] members = new int[k];
        for (int round = 0; round < 10; round++) {
            float[][] sum = new float[k][3];
            java.util.Arrays.fill(members, 0);
            for (int p = 0; p < count; p++) {
                int best = 0;
                float bd = Float.MAX_VALUE;
                for (int j = 0; j < k; j++) {
                    float dl = pts[p * 3] - c[j][0], da = pts[p * 3 + 1] - c[j][1], db = pts[p * 3 + 2] - c[j][2];
                    float d = dl * dl + da * da + db * db;
                    if (d < bd) {
                        bd = d;
                        best = j;
                    }
                }
                members[best]++;
                sum[best][0] += pts[p * 3];
                sum[best][1] += pts[p * 3 + 1];
                sum[best][2] += pts[p * 3 + 2];
            }
            for (int j = 0; j < k; j++) if (members[j] > 0) for (int d = 0; d < 3; d++) c[j][d] = sum[j][d] / members[j];
        }
        java.util.ArrayList<float[]> keep = new java.util.ArrayList<>();
        for (int j = 0; j < k; j++) if (members[j] >= Math.max(1, count / 50)) keep.add(c[j]);
        return keep.isEmpty() ? c : keep.toArray(new float[0][]);
    }

    /** sRGB to CIE Lab, where distances match how different colours look. */
    static void toLab(int argb, float[] out, int at) {
        float r = lin(((argb >> 16) & 255) / 255f), g = lin(((argb >> 8) & 255) / 255f), b = lin((argb & 255) / 255f);
        float x = (0.4124f * r + 0.3576f * g + 0.1805f * b) / 0.95047f;
        float y = 0.2126f * r + 0.7152f * g + 0.0722f * b;
        float z = (0.0193f * r + 0.1192f * g + 0.9505f * b) / 1.08883f;
        float fx = f(x), fy = f(y), fz = f(z);
        out[at] = 116 * fy - 16;
        out[at + 1] = 500 * (fx - fy);
        out[at + 2] = 200 * (fy - fz);
    }

    private static float lin(float c) { return c <= 0.04045f ? c / 12.92f : (float) Math.pow((c + 0.055f) / 1.055f, 2.4f); }

    private static float f(float t) { return t > 0.008856f ? (float) Math.cbrt(t) : 7.787f * t + 16f / 116f; }
}
