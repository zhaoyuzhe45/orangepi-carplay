package com.carplaybox.audio;
public final class MusicLyricsTest {
    private static void same(String want,String got){if(!want.equals(got))throw new AssertionError(want+" != "+got);}
    public static void main(String[] args){
        same("",new MusicLyrics(null).at(0));
        same("",new MusicLyrics("[ar:artist]\n[ti:title]").at(0));
        same("hello\nworld",new MusicLyrics("hello\nworld").at(0));
        MusicLyrics l=new MusicLyrics("[ar:artist]\n[00:01.50]one\n[00:03][00:05]two\n[00:06]three");
        same("",l.at(-1));same("one",l.at(0));same("one\ntwo",l.at(1500));same("two\nthree",l.at(5500));same("three",l.at(6000));
        same("two",new MusicLyrics("[offset:1000]\n[00:02]one\n[00:03]two").at(2000));
        same("",new MusicLyrics(new String(new char[32769])).at(0));
        System.out.println("PASS: optional lyrics, LRC timing/offset/multiple tags and unknown-position bounds");
    }
}
