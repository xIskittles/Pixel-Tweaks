package dev.pixelmods.tweaks;

import org.junit.Test;
import static org.junit.Assert.*;

public class NoticeGroupsTest {
    @Test public void singletonNeverShowsNumber(){
        assertEquals("",NoticeGroups.badge(1));
        assertEquals("2",NoticeGroups.badge(2));
        assertEquals("99+",NoticeGroups.badge(100));
    }
    @Test public void combinePerProfileAndPrioritizeNew(){
        NoticeGroups g=new NoticeGroups();
        g.add("a",1,"A",1,false);
        g.add("b",2,"B",1,false);
        g.add("b",2,"B",2,true);
        g.add("a",3,"A",1,false);
        assertEquals(3,g.lines());
        assertEquals(0,g.overflow());
        assertEquals("B",g.at(0).label);
        assertEquals(3,g.at(0).count);
        assertEquals(1,g.at(1).user);
        assertEquals(3,g.at(2).user);
        g.clear();
        g.add("a",1,"A",1,false);
        assertEquals(1,g.at(0).count);
        assertFalse(g.at(0).fresh);
    }
    @Test public void overflowIncludesReplacedThirdRow(){
        NoticeGroups g=new NoticeGroups();
        for(int i=0;i<6;i++) g.add("app"+i,i,"App",1,true);
        assertEquals(3,g.lines());
        assertEquals(4,g.overflow());
        assertEquals("Ещё 4 приложения",NoticeGroups.more(g.overflow()));
        assertEquals("Ещё 11 приложений",NoticeGroups.more(11));
        assertEquals("Ещё 21 приложение",NoticeGroups.more(21));
    }
}
