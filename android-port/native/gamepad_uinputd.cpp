#include <linux/input.h>
#include <linux/uinput.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <netinet/in.h>
#include <arpa/inet.h>
#include <unistd.h>
#include <fcntl.h>
#include <cerrno>
#include <cstdint>
#include <cstring>
#include <cstdio>
#include <cstdlib>
#include <cmath>
#include <algorithm>

static bool emit(int fd, unsigned short type, unsigned short code, int value) {
    input_event ev{}; ev.type=type; ev.code=code; ev.value=value;
    return write(fd,&ev,sizeof(ev))==(ssize_t)sizeof(ev);
}
static int axis(float v) { return (int)std::lround(std::max(-1.0f,std::min(1.0f,v))*32767.0f); }
static int createPad() {
    int fd=open("/dev/uinput",O_WRONLY|O_NONBLOCK|O_CLOEXEC);
    if(fd<0) return -errno;
    if(ioctl(fd,UI_SET_EVBIT,EV_KEY)<0 || ioctl(fd,UI_SET_EVBIT,EV_ABS)<0) {int e=errno;close(fd);return -e;}
    const int keys[]={BTN_SOUTH,BTN_EAST,BTN_WEST,BTN_NORTH,BTN_TL,BTN_TR,BTN_TL2,BTN_TR2,BTN_SELECT,BTN_START,BTN_THUMBL,BTN_THUMBR,KEY_UP,KEY_DOWN,KEY_LEFT,KEY_RIGHT};
    for(int k:keys) if(ioctl(fd,UI_SET_KEYBIT,k)<0){int e=errno;close(fd);return -e;}
    const int axes[]={ABS_X,ABS_Y,ABS_RX,ABS_RY,ABS_HAT0X,ABS_HAT0Y};
    for(int a:axes) if(ioctl(fd,UI_SET_ABSBIT,a)<0){int e=errno;close(fd);return -e;}
    uinput_user_dev d{}; std::strncpy(d.name,"Microsoft X-Box 360 pad",UINPUT_MAX_NAME_SIZE-1);
    d.id.bustype=BUS_USB;d.id.vendor=0x045e;d.id.product=0x028e;d.id.version=1;
    for(int a:{ABS_X,ABS_Y,ABS_RX,ABS_RY}){d.absmin[a]=-32768;d.absmax[a]=32767;d.absfuzz[a]=16;d.absflat[a]=128;}
    for(int a:{ABS_HAT0X,ABS_HAT0Y}){d.absmin[a]=-1;d.absmax[a]=1;}
    if(write(fd,&d,sizeof(d))!=(ssize_t)sizeof(d)||ioctl(fd,UI_DEV_CREATE)<0){int e=errno;close(fd);return -e;}
    usleep(150000);return fd;
}
static bool readFull(int fd, void* p, size_t n){char* b=(char*)p;while(n){ssize_t r=read(fd,b,n);if(r<=0)return false;b+=r;n-=r;}return true;}
static uint32_t readU32(int fd,bool &ok){uint32_t v=0;ok=readFull(fd,&v,4);return ntohl(v);}
static float readFloat(int fd,bool &ok){uint32_t v=readU32(fd,ok);float f;std::memcpy(&f,&v,4);return f;}
static bool sendState(int fd,int mask,float lx,float ly,float rx,float ry){
    const int codes[]={BTN_SOUTH,BTN_EAST,BTN_WEST,BTN_NORTH,BTN_TL,BTN_TR,BTN_TL2,BTN_TR2,BTN_SELECT,BTN_START,BTN_THUMBL,BTN_THUMBR,KEY_UP,KEY_DOWN,KEY_LEFT,KEY_RIGHT};
    bool ok=true;for(int i=0;i<16;i++)ok &= emit(fd,EV_KEY,codes[i],(mask>>i)&1);
    ok &= emit(fd,EV_ABS,ABS_X,axis(lx));ok &= emit(fd,EV_ABS,ABS_Y,axis(ly));
    ok &= emit(fd,EV_ABS,ABS_RX,axis(rx));ok &= emit(fd,EV_ABS,ABS_RY,axis(ry));
    ok &= emit(fd,EV_ABS,ABS_HAT0X,((mask>>15)&1)-((mask>>14)&1));
    ok &= emit(fd,EV_ABS,ABS_HAT0Y,((mask>>13)&1)-((mask>>12)&1));
    ok &= emit(fd,EV_SYN,SYN_REPORT,0);return ok;
}
int main(int argc,char**argv){
    int port=argc>1?std::atoi(argv[1]):39173;
    int pad=createPad();if(pad<0){std::fprintf(stderr,"uinput create failed errno=%d\n",-pad);return 2;}
    int server=socket(AF_INET,SOCK_STREAM|SOCK_CLOEXEC,0);if(server<0){ioctl(pad,UI_DEV_DESTROY);close(pad);return 3;}
    int yes=1;setsockopt(server,SOL_SOCKET,SO_REUSEADDR,&yes,sizeof(yes));
    sockaddr_in addr{};addr.sin_family=AF_INET;addr.sin_port=htons(port);addr.sin_addr.s_addr=htonl(INADDR_LOOPBACK);
    if(bind(server,(sockaddr*)&addr,sizeof(addr))<0||listen(server,1)<0){std::fprintf(stderr,"listen failed errno=%d\n",errno);close(server);ioctl(pad,UI_DEV_DESTROY);close(pad);return 4;}
    while(true){int c=accept4(server,nullptr,nullptr,SOCK_CLOEXEC);if(c<0){if(errno==EINTR)continue;break;}
        bool ok=true;while(ok){uint32_t m=readU32(c,ok);if(!ok)break;float lx=readFloat(c,ok),ly=readFloat(c,ok),rx=readFloat(c,ok),ry=readFloat(c,ok);if(ok)ok=sendState(pad,(int)m,lx,ly,rx,ry);}
        close(c);sendState(pad,0,0,0,0,0);
    }
    close(server);ioctl(pad,UI_DEV_DESTROY);close(pad);return 0;
}