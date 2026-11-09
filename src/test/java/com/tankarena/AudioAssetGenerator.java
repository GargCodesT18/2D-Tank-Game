package com.tankarena;

import javax.sound.sampled.*;
import java.io.*;
import java.nio.file.*;
import java.util.Random;

/** Original project audio synthesis, optional development tool; never used by the shipped runtime. */
public final class AudioAssetGenerator {
    private static final int RATE=22050;
    public static void main(String[] args)throws Exception {
        Path directory=Path.of("src/main/resources/audio");Files.createDirectories(directory);
        if(!java.util.Arrays.asList(args).contains("--results-only")) {
            write(directory,"click",.065,0);write(directory,"fire",.23,1);write(directory,"impact",.18,2);write(directory,"explosion",.8,3);write(directory,"music",12,4);
        }
        write(directory,"victory",1.6,5);write(directory,"defeat",1.6,6);write(directory,"draw",1.2,7);
        System.out.println("Original PCM WAV assets generated from repository Java synthesis code.");
    }
    private static void write(Path directory,String name,double duration,int kind)throws Exception {
        int frames=(int)(duration*RATE);byte[] pcm=new byte[frames*2];Random random=new Random(812+kind);double filtered=0,phase=0;
        for(int i=0;i<frames;i++) {
            double t=(double)i/RATE,sample;
            filtered=filtered*.91+(random.nextDouble()*2-1)*.09;
            if(kind==0)sample=Math.sin(t*2*Math.PI*(900-350*t/duration))*Math.exp(-t*70)*.28;
            else if(kind==1){phase+=2*Math.PI*(45+130*Math.exp(-t*22))/RATE;sample=(Math.sin(phase)*.65+filtered*2+((random.nextDouble()-.5)*Math.exp(-t*65)))*Math.exp(-t*18)*.7;}
            else if(kind==2)sample=(Math.sin(t*2*Math.PI*950)*.3+Math.sin(t*2*Math.PI*347)*.35+filtered)*Math.exp(-t*23)*.65;
            else if(kind==3)sample=(filtered*2.2+Math.sin(t*2*Math.PI*(42+20*Math.exp(-t*7)))*.35)*Math.exp(-t*5)*.75;
            else if(kind==4) {
                double[] notes={55,65.406,73.416,49};int chord=(int)(t/3)%4;double bass=notes[chord];
                double envelope=Math.pow(Math.sin(Math.PI*(t%3)/3),.7);
                sample=(Math.sin(t*2*Math.PI*bass)*.25+Math.sin(t*2*Math.PI*bass*2)*.10+
                        Math.sin(t*2*Math.PI*bass*2.9966)*.075+Math.sin(t*2*Math.PI*bass*2.3784)*.07)*envelope*.27;
                sample*=Math.min(1,t*3)*Math.min(1,(duration-t)*3);
            } else {
                double[][] motifs={{261.63,329.63,392,523.25},{293.66,261.63,220,146.83},{261.63,293.66,261.63,293.66}};
                double frequency=motifs[kind-5][Math.min(3,(int)(t/.28))],part=t%.28;
                double envelope=Math.min(1,t*18)*Math.exp(-part*6)*Math.min(1,(duration-t)*5);
                sample=(Math.sin(2*Math.PI*frequency*t)+.22*Math.sin(4*Math.PI*frequency*t))*envelope*.25;
            }
            short value=(short)(Math.max(-.94,Math.min(.94,sample))*32767);pcm[i*2]=(byte)value;pcm[i*2+1]=(byte)(value>>>8);
        }
        AudioFormat format=new AudioFormat(RATE,16,1,true,false);
        try(AudioInputStream audio=new AudioInputStream(new ByteArrayInputStream(pcm),format,frames)) {
            AudioSystem.write(audio,AudioFileFormat.Type.WAVE,directory.resolve(name+".wav").toFile());
        }
    }
    private AudioAssetGenerator() { }
}
