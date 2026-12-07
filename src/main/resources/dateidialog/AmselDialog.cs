// Windows-Dateidialog (IFileOpenDialog / IFileSaveDialog) fuer AMSEL.
// Wird von Windows PowerShell mit Add-Type uebersetzt (Teil von Windows, keine Installation).
// Grund: java.awt.FileDialog zeigt nur die alte Form ohne Adresszeile, und die .NET-Klasse
// OpenFileDialog laesst die Ansicht nicht einstellen. Hier: Adresszeile, Ansicht "Liste".
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;

namespace AmselDialog
{
    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    public struct FilterSpec
    {
        [MarshalAs(UnmanagedType.LPWStr)] public string Name;
        [MarshalAs(UnmanagedType.LPWStr)] public string Muster;
    }

    [ComImport, Guid("43826d1e-e718-42ee-bc55-a1e261c37bfe"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    public interface IShellItem
    {
        void BindToHandler(IntPtr pbc, ref Guid bhid, ref Guid riid, out IntPtr ppv);
        void GetParent(out IShellItem ppsi);
        void GetDisplayName(uint sigdnName, out IntPtr ppszName);
        void GetAttributes(uint sfgaoMask, out uint psfgaoAttribs);
        void Compare(IShellItem psi, uint hint, out int piOrder);
    }

    [ComImport, Guid("b63ea76d-1f85-456f-a19c-48159efa858b"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    public interface IShellItemArray
    {
        void BindToHandler(IntPtr pbc, ref Guid bhid, ref Guid riid, out IntPtr ppvOut);
        void GetPropertyStore(int flags, ref Guid riid, out IntPtr ppv);
        void GetPropertyDescriptionList(IntPtr keyType, ref Guid riid, out IntPtr ppv);
        void GetAttributes(int attribFlags, uint sfgaoMask, out uint psfgaoAttribs);
        void GetCount(out uint pdwNumItems);
        void GetItemAt(uint dwIndex, out IShellItem ppsi);
        void EnumItems(out IntPtr ppenumShellItems);
    }

    [ComImport, Guid("973510db-7d7f-452b-8975-74a85828d354"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    public interface IFileDialogEvents
    {
        [PreserveSig] int OnFileOk([MarshalAs(UnmanagedType.Interface)] object pfd);
        [PreserveSig] int OnFolderChanging([MarshalAs(UnmanagedType.Interface)] object pfd, IShellItem psiFolder);
        [PreserveSig] int OnFolderChange([MarshalAs(UnmanagedType.Interface)] object pfd);
        [PreserveSig] int OnSelectionChange([MarshalAs(UnmanagedType.Interface)] object pfd);
        [PreserveSig] int OnShareViolation([MarshalAs(UnmanagedType.Interface)] object pfd, IShellItem psi, out int pResponse);
        [PreserveSig] int OnTypeChange([MarshalAs(UnmanagedType.Interface)] object pfd);
        [PreserveSig] int OnOverwrite([MarshalAs(UnmanagedType.Interface)] object pfd, IShellItem psi, out int pResponse);
    }

    // IFileOpenDialog = IFileDialog + GetResults/GetSelectedItems (Reihenfolge der Methoden = vtable)
    [ComImport, Guid("d57c7288-d4ad-4768-be02-9d969532d960"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    public interface IFileOpenDialog
    {
        [PreserveSig] int Show(IntPtr parent);
        void SetFileTypes(uint cFileTypes, [MarshalAs(UnmanagedType.LPArray)] FilterSpec[] rgFilterSpec);
        void SetFileTypeIndex(uint iFileType);
        void GetFileTypeIndex(out uint piFileType);
        void Advise(IFileDialogEvents pfde, out uint pdwCookie);
        void Unadvise(uint dwCookie);
        void SetOptions(uint fos);
        void GetOptions(out uint pfos);
        void SetDefaultFolder(IShellItem psi);
        void SetFolder(IShellItem psi);
        void GetFolder(out IShellItem ppsi);
        void GetCurrentSelection(out IShellItem ppsi);
        void SetFileName([MarshalAs(UnmanagedType.LPWStr)] string pszName);
        void GetFileName([MarshalAs(UnmanagedType.LPWStr)] out string pszName);
        void SetTitle([MarshalAs(UnmanagedType.LPWStr)] string pszTitle);
        void SetOkButtonLabel([MarshalAs(UnmanagedType.LPWStr)] string pszText);
        void SetFileNameLabel([MarshalAs(UnmanagedType.LPWStr)] string pszLabel);
        void GetResult(out IShellItem ppsi);
        void AddPlace(IShellItem psi, int fdap);
        void SetDefaultExtension([MarshalAs(UnmanagedType.LPWStr)] string pszDefaultExtension);
        void Close(int hr);
        void SetClientGuid(ref Guid guid);
        void ClearClientData();
        void SetFilter(IntPtr pFilter);
        void GetResults(out IShellItemArray ppenum);
        void GetSelectedItems(out IShellItemArray ppsai);
    }

    // IFileSaveDialog: nur der IFileDialog-Teil wird gebraucht (bis SetDefaultExtension; Reihenfolge = vtable)
    [ComImport, Guid("84bccd23-5fde-4cdb-aea4-af64b83d78ab"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    public interface IFileSaveDialog
    {
        [PreserveSig] int Show(IntPtr parent);
        void SetFileTypes(uint cFileTypes, [MarshalAs(UnmanagedType.LPArray)] FilterSpec[] rgFilterSpec);
        void SetFileTypeIndex(uint iFileType);
        void GetFileTypeIndex(out uint piFileType);
        void Advise(IFileDialogEvents pfde, out uint pdwCookie);
        void Unadvise(uint dwCookie);
        void SetOptions(uint fos);
        void GetOptions(out uint pfos);
        void SetDefaultFolder(IShellItem psi);
        void SetFolder(IShellItem psi);
        void GetFolder(out IShellItem ppsi);
        void GetCurrentSelection(out IShellItem ppsi);
        void SetFileName([MarshalAs(UnmanagedType.LPWStr)] string pszName);
        void GetFileName([MarshalAs(UnmanagedType.LPWStr)] out string pszName);
        void SetTitle([MarshalAs(UnmanagedType.LPWStr)] string pszTitle);
        void SetOkButtonLabel([MarshalAs(UnmanagedType.LPWStr)] string pszText);
        void SetFileNameLabel([MarshalAs(UnmanagedType.LPWStr)] string pszLabel);
        void GetResult(out IShellItem ppsi);
        void AddPlace(IShellItem psi, int fdap);
        void SetDefaultExtension([MarshalAs(UnmanagedType.LPWStr)] string pszDefaultExtension);
    }

    [ComImport, Guid("6d5140c1-7436-11ce-8034-00aa006009fa"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    public interface IServiceProvider
    {
        [PreserveSig] int QueryService(ref Guid guidService, ref Guid riid, out IntPtr ppvObject);
    }

    // Nur die ersten beiden Methoden von IFolderView (Ansicht lesen/setzen)
    [ComImport, Guid("cde725b0-ccc9-4519-917e-325d72fab4ce"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    public interface IFolderView
    {
        [PreserveSig] int GetCurrentViewMode(out uint pViewMode);
        [PreserveSig] int SetCurrentViewMode(uint viewMode);
    }

    [ComImport, Guid("DC1C5A9C-E88A-4dde-A5A1-60F82A20AEF7")] public class FileOpenDialogKlasse { }
    [ComImport, Guid("C0B4E2F3-BA21-4773-8DBA-335EC946EB8B")] public class FileSaveDialogKlasse { }

    /** Stellt bei jedem Ordnerwechsel die Ansicht "Liste" ein. */
    [ComVisible(true)]
    public class ListenAnsicht : IFileDialogEvents
    {
        const uint FVM_LIST = 3;
        static Guid IID_IFolderView = new Guid("cde725b0-ccc9-4519-917e-325d72fab4ce");

        public int OnFileOk(object pfd) { return 0; }
        public int OnFolderChanging(object pfd, IShellItem psiFolder) { return 0; }
        public int OnFolderChange(object pfd)
        {
            try
            {
                var sp = pfd as IServiceProvider;
                if (sp == null) return 0;
                Guid sid = IID_IFolderView, iid = IID_IFolderView;
                IntPtr p;
                if (sp.QueryService(ref sid, ref iid, out p) == 0 && p != IntPtr.Zero)
                {
                    var fv = (IFolderView)Marshal.GetObjectForIUnknown(p);
                    uint aktuell;
                    if (fv.GetCurrentViewMode(out aktuell) != 0 || aktuell != FVM_LIST) fv.SetCurrentViewMode(FVM_LIST);
                    Marshal.Release(p);
                }
            }
            catch { }
            return 0;
        }
        public int OnSelectionChange(object pfd) { return 0; }
        public int OnShareViolation(object pfd, IShellItem psi, out int pResponse) { pResponse = 0; return 0; }
        public int OnTypeChange(object pfd) { return 0; }
        public int OnOverwrite(object pfd, IShellItem psi, out int pResponse) { pResponse = 0; return 0; }
    }

    public static class Dialog
    {
        [DllImport("shell32.dll", CharSet = CharSet.Unicode, PreserveSig = false)]
        static extern void SHCreateItemFromParsingName(string pszPath, IntPtr pbc, ref Guid riid, out IShellItem ppv);

        const uint FOS_OVERWRITEPROMPT = 0x2, FOS_NOCHANGEDIR = 0x8, FOS_FORCEFILESYSTEM = 0x40,
            FOS_NOVALIDATE = 0x100, FOS_ALLOWMULTISELECT = 0x200, FOS_PATHMUSTEXIST = 0x800, FOS_FILEMUSTEXIST = 0x1000;
        const uint SIGDN_FILESYSPATH = 0x80058000;

        static FilterSpec[] Filter(string text)
        {
            var teile = (text ?? "").Split('|');
            var liste = new List<FilterSpec>();
            for (int i = 0; i + 1 < teile.Length; i += 2) liste.Add(new FilterSpec { Name = teile[i], Muster = teile[i + 1] });
            if (liste.Count == 0) liste.Add(new FilterSpec { Name = "Alle Dateien", Muster = "*.*" });
            return liste.ToArray();
        }

        static IShellItem Ordner(string pfad)
        {
            if (string.IsNullOrEmpty(pfad) || !System.IO.Directory.Exists(pfad)) return null;
            try { Guid iid = typeof(IShellItem).GUID; IShellItem si; SHCreateItemFromParsingName(pfad, IntPtr.Zero, ref iid, out si); return si; }
            catch { return null; }
        }

        static string Pfad(IShellItem si)
        {
            IntPtr p; si.GetDisplayName(SIGDN_FILESYSPATH, out p);
            try { return Marshal.PtrToStringUni(p); } finally { Marshal.FreeCoTaskMem(p); }
        }

        /** Ergebnis: erste Zeile "I:<Typ-Index ab 1>", dann je Datei der Pfad; null = abgebrochen. */
        public static string[] Oeffnen(string titel, string filter, int filterIndex, bool mehrere, bool ordner,
                                       string platzhalter, string start, long besitzer)
        {
            var d = (IFileOpenDialog)new FileOpenDialogKlasse();
            uint fos; d.GetOptions(out fos);
            fos |= FOS_FORCEFILESYSTEM | FOS_PATHMUSTEXIST | FOS_NOCHANGEDIR;
            if (mehrere) fos |= FOS_ALLOWMULTISELECT;
            // Ordner waehlbar: Platzhalter im Feld Dateiname, also keine Pruefung des Namens
            if (ordner) { fos |= FOS_NOVALIDATE; fos &= ~FOS_FILEMUSTEXIST; } else fos |= FOS_FILEMUSTEXIST;
            d.SetOptions(fos);
            d.SetTitle(titel);
            var specs = Filter(filter);
            d.SetFileTypes((uint)specs.Length, specs);
            d.SetFileTypeIndex((uint)Math.Max(1, filterIndex));
            var s = Ordner(start); if (s != null) d.SetFolder(s);
            if (ordner && !string.IsNullOrEmpty(platzhalter)) d.SetFileName(platzhalter);
            var ereignisse = new ListenAnsicht(); uint cookie; d.Advise(ereignisse, out cookie);
            try
            {
                if (d.Show(new IntPtr(besitzer)) != 0) return null;
                var aus = new List<string>();
                uint idx; d.GetFileTypeIndex(out idx); aus.Add("I:" + idx);
                IShellItemArray arr; d.GetResults(out arr);
                uint n; arr.GetCount(out n);
                for (uint i = 0; i < n; i++) { IShellItem si; arr.GetItemAt(i, out si); aus.Add(Pfad(si)); }
                return aus.ToArray();
            }
            finally { d.Unadvise(cookie); }
        }

        public static string[] Speichern(string titel, string filter, int filterIndex, string start, string name, long besitzer)
        {
            var d = (IFileSaveDialog)new FileSaveDialogKlasse();
            uint fos; d.GetOptions(out fos);
            d.SetOptions(fos | FOS_FORCEFILESYSTEM | FOS_PATHMUSTEXIST | FOS_NOCHANGEDIR | FOS_OVERWRITEPROMPT);
            d.SetTitle(titel);
            var specs = Filter(filter);
            d.SetFileTypes((uint)specs.Length, specs);
            d.SetFileTypeIndex((uint)Math.Max(1, filterIndex));
            // Endung des gewaehlten Typs anhaengen lassen (Windows passt sie beim Typwechsel an):
            // so gilt die Rueckfrage vor dem Ueberschreiben fuer den Namen, der wirklich geschrieben wird
            int wahl = Math.Min(Math.Max(1, filterIndex), specs.Length) - 1;
            string muster = specs[wahl].Muster.Split(';')[0];
            if (muster.StartsWith("*.") && muster.IndexOf('*', 1) < 0) d.SetDefaultExtension(muster.Substring(2));
            var s = Ordner(start); if (s != null) d.SetFolder(s);
            if (!string.IsNullOrEmpty(name)) d.SetFileName(name);
            var ereignisse = new ListenAnsicht(); uint cookie; d.Advise(ereignisse, out cookie);
            try
            {
                if (d.Show(new IntPtr(besitzer)) != 0) return null;
                uint idx; d.GetFileTypeIndex(out idx);
                IShellItem si; d.GetResult(out si);
                return new[] { "I:" + idx, Pfad(si) };
            }
            finally { d.Unadvise(cookie); }
        }
    }
}
