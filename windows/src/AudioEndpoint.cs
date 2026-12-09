using System;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;

namespace GpsAlarm
{
    [ComImport, Guid("BCDE0395-E52F-467C-8E3D-C4579291692E")]
    class MMDeviceEnumeratorCom { }

    [Guid("A95664D2-9614-4F35-A746-DE8DB63617E6"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IMMDeviceEnumerator
    {
        int EnumAudioEndpoints(int dataFlow, int stateMask, out IntPtr devices);
        int GetDefaultAudioEndpoint(int dataFlow, int role, out IMMDevice endpoint);
    }

    [Guid("D666063F-1587-4E43-81F1-B948E807363F"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IMMDevice
    {
        int Activate(ref Guid iid, int clsCtx, IntPtr activationParams, [MarshalAs(UnmanagedType.IUnknown)] out object iface);
        int OpenPropertyStore(int access, out IPropertyStore store);
        int GetId([MarshalAs(UnmanagedType.LPWStr)] out string id);
        int GetState(out int state);
    }

    [Guid("886d8eeb-8cf2-4446-8d02-cdba1dbdcf99"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IPropertyStore
    {
        int GetCount(out int count);
        int GetAt(int index, out PropertyKey key);
        int GetValue(ref PropertyKey key, out PropVariant value);
        int SetValue(ref PropertyKey key, ref PropVariant value);
        int Commit();
    }

    [StructLayout(LayoutKind.Sequential)]
    struct PropertyKey { public Guid fmtid; public int pid; }

    // PROPVARIANT is 24 bytes on x64; the value union starts at offset 8.
    [StructLayout(LayoutKind.Explicit, Size = 24)]
    struct PropVariant
    {
        [FieldOffset(0)] public short vt;
        [FieldOffset(8)] public IntPtr ptr;
        [FieldOffset(8)] public int intVal;
    }

    [Guid("5CDF2C82-841E-4546-9722-0CF74078229A"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IAudioEndpointVolume
    {
        int RegisterControlChangeNotify(IntPtr notify);
        int UnregisterControlChangeNotify(IntPtr notify);
        int GetChannelCount(out int count);
        int SetMasterVolumeLevel(float level, ref Guid ctx);
        int SetMasterVolumeLevelScalar(float level, ref Guid ctx);
        int GetMasterVolumeLevel(out float level);
        int GetMasterVolumeLevelScalar(out float level);
        int SetChannelVolumeLevel(int ch, float level, ref Guid ctx);
        int SetChannelVolumeLevelScalar(int ch, float level, ref Guid ctx);
        int GetChannelVolumeLevel(int ch, out float level);
        int GetChannelVolumeLevelScalar(int ch, out float level);
        int SetMute([MarshalAs(UnmanagedType.Bool)] bool mute, ref Guid ctx);
        int GetMute([MarshalAs(UnmanagedType.Bool)] out bool mute);
    }

    public class AudioEndpointState
    {
        public string Name;
        public int FormFactor; // EndpointFormFactor: 1 speakers, 3 headphones, 5 headset, ...
        public float Volume;
        public bool Muted;
    }

    public static class AudioEndpoint
    {
        static readonly PropertyKey FriendlyName = new PropertyKey { fmtid = new Guid("a45c254e-df1c-4efd-8020-67d146a850e0"), pid = 14 };
        static readonly PropertyKey FormFactorKey = new PropertyKey { fmtid = new Guid("1da5d803-d492-4edd-8c23-e0c0ffee7f0e"), pid = 0 };

        public static AudioEndpointState GetDefault()
        {
            var enumerator = (IMMDeviceEnumerator)new MMDeviceEnumeratorCom();
            IMMDevice device;
            Marshal.ThrowExceptionForHR(enumerator.GetDefaultAudioEndpoint(0, 1, out device));
            IPropertyStore props;
            Marshal.ThrowExceptionForHR(device.OpenPropertyStore(0, out props));

            var nameKey = FriendlyName;
            PropVariant name;
            props.GetValue(ref nameKey, out name);
            var formKey = FormFactorKey;
            PropVariant form;
            props.GetValue(ref formKey, out form);

            Guid iid = typeof(IAudioEndpointVolume).GUID;
            object obj;
            Marshal.ThrowExceptionForHR(device.Activate(ref iid, 23, IntPtr.Zero, out obj));
            var volume = (IAudioEndpointVolume)obj;
            float level;
            volume.GetMasterVolumeLevelScalar(out level);
            bool muted;
            volume.GetMute(out muted);

            return new AudioEndpointState
            {
                Name = name.ptr == IntPtr.Zero ? "" : Marshal.PtrToStringUni(name.ptr),
                FormFactor = form.intVal,
                Volume = level,
                Muted = muted,
            };
        }
    }

    public static class Pcm
    {
        public static byte[] Wav(byte[] pcm16Mono, int sampleRate)
        {
            var ms = new MemoryStream();
            var w = new BinaryWriter(ms);
            w.Write(Encoding.ASCII.GetBytes("RIFF")); w.Write(36 + pcm16Mono.Length);
            w.Write(Encoding.ASCII.GetBytes("WAVEfmt ")); w.Write(16); w.Write((short)1); w.Write((short)1);
            w.Write(sampleRate); w.Write(sampleRate * 2); w.Write((short)2); w.Write((short)16);
            w.Write(Encoding.ASCII.GetBytes("data")); w.Write(pcm16Mono.Length); w.Write(pcm16Mono);
            return ms.ToArray();
        }

        // Scales the 16-bit samples of a WAV's data chunk, clipping at full scale.
        public static byte[] ApplyGain(byte[] wav, double gain)
        {
            int dataAt, dataLen, byteRate;
            if (!FindData(wav, out dataAt, out dataLen, out byteRate)) return wav;
            var o = (byte[])wav.Clone();
            for (int i = dataAt; i + 1 < dataAt + dataLen; i += 2)
            {
                int v = (int)(BitConverter.ToInt16(wav, i) * gain);
                v = Math.Max(short.MinValue, Math.Min(short.MaxValue, v));
                o[i] = (byte)(v & 0xff);
                o[i + 1] = (byte)((v >> 8) & 0xff);
            }
            return o;
        }

        public static double DurationSeconds(byte[] wav)
        {
            int dataAt, dataLen, byteRate;
            if (!FindData(wav, out dataAt, out dataLen, out byteRate) || byteRate == 0) return 2.0;
            return (double)dataLen / byteRate;
        }

        static bool FindData(byte[] wav, out int dataAt, out int dataLen, out int byteRate)
        {
            dataAt = -1; dataLen = 0; byteRate = 0;
            int pos = 12;
            while (pos + 8 <= wav.Length)
            {
                string id = Encoding.ASCII.GetString(wav, pos, 4);
                int len = BitConverter.ToInt32(wav, pos + 4);
                if (id == "fmt ") byteRate = BitConverter.ToInt32(wav, pos + 16);
                if (id == "data")
                {
                    dataAt = pos + 8;
                    dataLen = Math.Min(len, wav.Length - dataAt);
                    return true;
                }
                pos += 8 + len + (len & 1);
            }
            return false;
        }
    }
}
