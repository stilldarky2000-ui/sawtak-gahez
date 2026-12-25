package com.sawtak.gahez;

import de.sciss.jump3r.mp3.BitStream;
import de.sciss.jump3r.mp3.GainAnalysis;
import de.sciss.jump3r.mp3.ID3Tag;
import de.sciss.jump3r.mp3.Lame;
import de.sciss.jump3r.mp3.LameGlobalFlags;
import de.sciss.jump3r.mp3.MPEGMode;
import de.sciss.jump3r.mp3.Presets;
import de.sciss.jump3r.mp3.Quantize;
import de.sciss.jump3r.mp3.QuantizePVT;
import de.sciss.jump3r.mp3.Reservoir;
import de.sciss.jump3r.mp3.Takehiro;
import de.sciss.jump3r.mp3.VBRTag;
import de.sciss.jump3r.mp3.VbrMode;
import de.sciss.jump3r.mp3.Version;
import de.sciss.jump3r.mpg.Common;
import de.sciss.jump3r.mpg.Interface;
import de.sciss.jump3r.mpg.MPGLib;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;

/**
 * Converts Gemini's WAV (PCM16) output to a real MP3 using jump3r, a pure-Java
 * port of the LAME encoder (LGPL, libs/jump3r-1.0.5.jar). Android has no built-in
 * MP3 encoder, so this library is bundled. 64 kbps keeps speech clear at
 * roughly 0.48 MB per minute (WAV is ~2.8 MB/min).
 * We wire the LAME core modules directly instead of jump3r's lowlevel
 * LameEncoder, which depends on javax.sound (not present on Android).
 * Any failure throws; the caller keeps the original WAV so audio is never lost.
 */
public class AudioCompressor {

    public static class WavInfo {
        public int channels;
        public int sampleRate;
        public int bitsPerSample;
        public int audioFormat;
        public int dataOffset;
        public int dataLength;
    }

    /** Pure-Java WAV header parser (unit-testable off-device). */
    public static WavInfo parseWav(byte[] w) throws Exception {
        if (w == null || w.length < 44) throw new Exception("wav too small");
        if (!ascii(w, 0, "RIFF") || !ascii(w, 8, "WAVE")) throw new Exception("not wav");
        WavInfo info = new WavInfo();
        boolean haveFmt = false, haveData = false;
        int pos = 12;
        while (pos + 8 <= w.length) {
            String id = new String(w, pos, 4, "US-ASCII");
            long size = u32le(w, pos + 4);
            int body = pos + 8;
            if (body + size > w.length) size = w.length - body;
            if (id.equals("fmt ") && size >= 16) {
                info.audioFormat = u16le(w, body);
                info.channels = u16le(w, body + 2);
                info.sampleRate = (int) u32le(w, body + 4);
                info.bitsPerSample = u16le(w, body + 14);
                haveFmt = true;
            } else if (id.equals("data")) {
                info.dataOffset = body;
                info.dataLength = (int) size;
                haveData = true;
            }
            pos = body + (int) size + ((size % 2 == 1) ? 1 : 0);
            if (haveFmt && haveData) break;
        }
        if (!haveFmt || !haveData) throw new Exception("wav missing chunks");
        if (info.audioFormat != 1 || info.bitsPerSample != 16)
            throw new Exception("only PCM16 wav supported");
        if (info.channels < 1 || info.channels > 2 || info.sampleRate < 8000)
            throw new Exception("bad wav format");
        int frame = info.channels * 2;
        info.dataLength -= info.dataLength % frame;
        if (info.dataLength <= 0) throw new Exception("wav empty");
        return info;
    }

    private static boolean ascii(byte[] w, int off, String s) {
        for (int i = 0; i < s.length(); i++) if (w[off + i] != (byte) s.charAt(i)) return false;
        return true;
    }
    private static int u16le(byte[] w, int off) {
        return (w[off] & 0xFF) | ((w[off + 1] & 0xFF) << 8);
    }
    private static long u32le(byte[] w, int off) {
        return (w[off] & 0xFFL) | ((w[off + 1] & 0xFFL) << 8)
            | ((w[off + 2] & 0xFFL) << 16) | ((w[off + 3] & 0xFFL) << 24);
    }

    /** Encodes WAV bytes to a real MP3 at outFile. Throws on any failure. */
    public static void wavToMp3(byte[] wav, File outFile) throws Exception {
        WavInfo info = parseWav(wav);

        Lame lame = new Lame();
        GainAnalysis ga = new GainAnalysis();
        BitStream bs = new BitStream();
        Presets p = new Presets();
        QuantizePVT qupvt = new QuantizePVT();
        Quantize qu = new Quantize();
        VBRTag vbr = new VBRTag();
        Version ver = new Version();
        ID3Tag id3 = new ID3Tag();
        Reservoir rv = new Reservoir();
        Takehiro tak = new Takehiro();
        MPGLib mpg = new MPGLib();
        Interface intf = new Interface();
        Common common = new Common();

        lame.setModules(ga, bs, p, qupvt, qu, vbr, ver, id3, mpg);
        bs.setModules(ga, mpg, ver, vbr);
        id3.setModules(bs, ver);
        p.setModules(lame);
        qu.setModules(bs, rv, qupvt, tak);
        qupvt.setModules(tak, rv, lame.enc.psy);
        rv.setModules(bs);
        tak.setModules(qupvt);
        vbr.setModules(lame, bs, ver);
        mpg.setModules(intf, common);
        intf.setModules(vbr, common);

        LameGlobalFlags gfp = lame.lame_init();
        gfp.num_channels = info.channels;
        gfp.in_samplerate = info.sampleRate;
        gfp.out_samplerate = 0;
        gfp.brate = 64;
        gfp.quality = 5;
        gfp.mode = info.channels == 1 ? MPEGMode.MONO : MPEGMode.JOINT_STEREO;
        gfp.VBR = VbrMode.vbr_off;
        gfp.bWriteVbrTag = false;
        gfp.write_id3tag_automatic = false;
        gfp.num_samples = info.dataLength / (info.channels * 2);
        int rc = lame.lame_init_params(gfp);
        if (rc < 0) throw new Exception("lame_init_params failed: " + rc);

        ByteArrayOutputStream mp3 = new ByteArrayOutputStream();
        int framesTotal = gfp.num_samples;
        int chunkFrames = 8192;
        int[] left = new int[chunkFrames];
        int[] right = new int[chunkFrames];
        byte[] outBuf = new byte[chunkFrames * 2 + 8192];
        int done = 0;
        while (done < framesTotal) {
            int n = Math.min(chunkFrames, framesTotal - done);
            for (int i = 0; i < n; i++) {
                int off = info.dataOffset + (done + i) * info.channels * 2;
                left[i] = (short) u16le(wav, off);
                right[i] = info.channels == 2 ? (short) u16le(wav, off + 2) : left[i];
            }
            int written = lame.lame_encode_buffer_int(gfp, left, right, n, outBuf, 0, outBuf.length);
            if (written < 0) throw new Exception("lame_encode failed: " + written);
            if (written > 0) mp3.write(outBuf, 0, written);
            done += n;
        }
        int flushed = lame.lame_encode_flush(gfp, outBuf, 0, outBuf.length);
        if (flushed < 0) throw new Exception("lame_flush failed: " + flushed);
        if (flushed > 0) mp3.write(outBuf, 0, flushed);
        lame.lame_close(gfp);

        byte[] data = mp3.toByteArray();
        if (data.length < 1024) throw new Exception("mp3 too small");
        // Sanity: MP3 frame sync (0xFFEx) somewhere near the start.
        boolean sync = false;
        for (int i = 0; i + 1 < Math.min(data.length, 4096); i++) {
            if ((data[i] & 0xFF) == 0xFF && (data[i + 1] & 0xE0) == 0xE0) { sync = true; break; }
        }
        if (!sync) throw new Exception("mp3 frame sync not found");
        try (FileOutputStream os = new FileOutputStream(outFile)) { os.write(data); }
    }
}
